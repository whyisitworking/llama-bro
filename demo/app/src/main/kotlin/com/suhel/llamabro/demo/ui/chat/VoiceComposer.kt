package com.suhel.llamabro.demo.ui.chat

import com.suhel.llamabro.demo.R
import com.suhel.llamabro.demo.audio.RecordingFailure
import com.suhel.llamabro.demo.audio.Take
import com.suhel.llamabro.demo.audio.VoiceRecorder
import com.suhel.llamabro.demo.chat.ChatEngine
import com.suhel.llamabro.demo.data.db.MessageDocument
import com.suhel.llamabro.demo.runtime.Limit
import com.suhel.llamabro.demo.runtime.Limits
import com.suhel.llamabro.demo.text.UiText
import com.suhel.llamabro.demo.text.uiText
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch

/** A recording as the bar shows it: [settling] once it is being sent or dropped, when nothing more can be done. */
data class TakeShown(val take: Take, val settling: Boolean = false)

/** What a voice message takes from the message bar with it. */
class BarAttachments(
    val photos: () -> List<String>,
    /** Null where none can be attached. */
    val document: DocumentDraft?,
    /** A send starts. */
    val onSend: () -> Unit,
    /** It was taken, with these photos. */
    val onSent: (photos: List<String>) -> Unit,
)

/**
 * The message bar's voice messages (D76, D192): recording one for a model that hears, keeping it when the screen is
 * left or the hold is taken away, and sending it, with the photos in the bar, as the message. A view model owns one,
 * over its chat's [handle], and calls it on the main thread.
 */
class VoiceComposer(
    private val recorder: VoiceRecorder,
    private val handle: ChatEngine.ChatHandle,
    private val scope: CoroutineScope,
    /** Whether a recording may start now: the model hears and no message is being edited. */
    private val canRecord: () -> Boolean,
    /** The bar's own send, so a voice message and a typed one never go at once, and the photos it carries. */
    private val sending: Sending,
    /** What else is in the bar, which goes with the voice message. */
    private val bar: BarAttachments,
    /** A recording started. */
    private val onStart: () -> Unit,
    /** A plain line when the microphone can't be opened, or a voice message holds no speech or can't be sent. */
    private val problem: (UiText) -> Unit,
) {
    /** The recording under way or waiting. */
    val take: StateFlow<Take?> get() = recorder.take

    /** What is becoming of the recording. */
    private enum class Outcome { Discarded, Settling }

    // the first of a send, a release and a discard decides, until it is done; null while nothing has been asked
    private val outcome = MutableStateFlow<Outcome?>(null)

    /** The recording the bar shows; one thrown away leaves at once, while its file is still being closed. */
    val shown: Flow<TakeShown?> =
        combine(take, outcome) { take, outcome ->
            take?.takeUnless { outcome == Outcome.Discarded }?.let { TakeShown(it, settling = outcome != null) }
        }

    // external event: the microphone permission refused
    private val _limit = MutableStateFlow<Limit?>(null)

    /** The microphone was refused: its line, until it is allowed. */
    val limit: StateFlow<Limit?> = _limit.asStateFlow()

    /**
     * Starts a recording, once the microphone is allowed; false, and nothing starts, while a reply is coming or
     * something is recorded already.
     */
    fun start(): Boolean {
        if (take.value != null || !canRecord() || handle.busy.value) return false
        onStart()
        return recorder.start(
            onFailure = { failure ->
                problem(
                    when (failure) {
                        RecordingFailure.Microphone -> uiText(R.string.common_microphone_not_opened)
                        RecordingFailure.Storage -> uiText(R.string.chat_recording_not_saved)
                    },
                )
            },
        )
    }

    /** The microphone permission was refused: a line with the way to Android's settings for the app. */
    fun refused() {
        _limit.value = Limits.microphone()
    }

    /** The microphone is allowed, whatever it was asked for: the line about it is no longer true. */
    fun allowed() {
        _limit.value = null
    }

    /** Stops recording and keeps the recording in the bar: the screen was left, or the system took the hold. */
    fun pause() {
        if (recorder.take.value?.live == true) scope.launch { recorder.stop() }
    }

    /** Throws the recording away; false when it is being sent or dropped already. */
    fun discard(): Boolean {
        if (!outcome.compareAndSet(null, Outcome.Discarded)) return false
        scope.launch { deciding { recorder.discard() } }
        return true
    }

    /** Sends the recording as a voice message; when the engine refuses it, the recording stays in the bar. */
    fun send() = settle { true }

    /**
     * The finger that held the recording lifted (D192): it is sent if it holds speech, and dropped with a line saying
     * so if it doesn't, as a hold is easily made by accident.
     */
    fun release() = settle { heard() }

    /**
     * Stops the recording, so the microphone is closed whatever comes of it, then sends it if it [isMessage]. All of it
     * is the bar's send, which runs to its end also when the screen is left meanwhile (D221), and has the photos
     * and the document from the start. When the bar is sending already, a recording that [isMessage] stays in it.
     */
    private fun settle(isMessage: suspend () -> Boolean) {
        if (!outcome.compareAndSet(null, Outcome.Settling)) return
        bar.onSend()
        val sent = bar.photos()
        val started =
            sending.start(scope, sent) {
                // before anything waits: Back meanwhile deletes a document no send has
                val attached = bar.document?.carry()
                var taken = false
                try {
                    deciding {
                        recorder.stop()
                        taken = isMessage() && sendTake(sent, attached)
                    }
                } finally {
                    bar.document?.ended(taken)
                }
            }
        if (!started) {
            scope.launch {
                deciding {
                    recorder.stop()
                    isMessage()
                }
            }
        }
    }

    /** Whether the stopped recording holds speech; one that doesn't is dropped. */
    private suspend fun heard(): Boolean =
        when (take.value?.spoken) {
            // the microphone or the recording failed under the finger, and its own line said so
            null -> {
                false
            }

            true -> {
                true
            }

            false -> {
                recorder.discard()
                problem(uiText(R.string.chat_nothing_heard))
                false
            }
        }

    /** Runs [what], which was decided for the recording, and lets the next thing be decided. */
    private suspend fun deciding(what: suspend () -> Unit) {
        try {
            what()
        } finally {
            outcome.value = null
        }
    }

    /** Whether the recording was taken as a message, with [sent] and [attached]. */
    private suspend fun sendTake(sent: List<String>, attached: MessageDocument?): Boolean =
        try {
            val voice = recorder.finish()
            if (voice == null) recorder.discard()
            val taken = voice != null && handle.send("", sent, voice, attached)
            if (taken) {
                recorder.clear()
                bar.onSent(sent)
            }
            taken
        } catch (e: CancellationException) {
            throw e
        } catch (ignored: Exception) {
            // as the typed send: the database refused the message (its chat went meanwhile), so the recording
            // stays in the bar and the bar says so, rather than the app crashing
            problem(uiText(R.string.common_message_not_sent))
            false
        }
}
