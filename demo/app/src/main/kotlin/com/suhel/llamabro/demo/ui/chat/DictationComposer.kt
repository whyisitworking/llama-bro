package com.suhel.llamabro.demo.ui.chat

import android.util.Log
import com.suhel.llamabro.Model
import com.suhel.llamabro.demo.R
import com.suhel.llamabro.demo.audio.RecordingFailure
import com.suhel.llamabro.demo.runtime.ModelHold
import com.suhel.llamabro.demo.runtime.holdUncancelled
import com.suhel.llamabro.demo.text.UiText
import com.suhel.llamabro.demo.text.uiText
import com.suhel.llamabro.demo.voice.Dictation
import com.suhel.llamabro.demo.voice.DictationResult
import com.suhel.llamabro.demo.voice.DictationState
import com.suhel.llamabro.demo.voice.ListeningEnd
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/** Dictation as the bar shows it: [preparing] while the model gets ready, then the [dictation]'s own state. */
data class DictationShown(val preparing: Boolean, val dictation: DictationState)

/**
 * The message bar's dictation (D140): a tap on the mic holds the chat's model, listens, and writes what is heard into
 * the draft when the person says they are done or pauses (D193); one in which nothing is said is dropped. A view model
 * owns one and calls [discard] when it is cleared. The model stays held while dictating, so it isn't released under the
 * transcription and a send after it finds it loaded.
 *
 * Confined to the main thread: it is called there, [scope] runs there, and its state is written only there. The
 * dictation's own callbacks, on its thread, only show a line and launch onto [scope].
 */
class DictationComposer(
    private val scope: CoroutineScope,
    /** A hold on the chat's model (`ChatHandle.holdModel`); null when it can't be had. */
    private val hold: suspend () -> ModelHold?,
    /** A dictation over the held model, in the language the person chose (null: the model tells). */
    private val newDictation: (Model, String?) -> Dictation,
    private val language: suspend () -> String?,
    /** Whether dictation may start now: the model hears, no reply is coming, no voice message is being recorded. */
    private val canDictate: () -> Boolean,
    /** The words heard, once done, for the draft. */
    private val onText: (String) -> Unit,
    /** Dictation started. */
    private val onUsed: () -> Unit,
    /** A plain line when the microphone can't be opened or nothing could be written down. */
    private val problem: (UiText) -> Unit,
) {
    /** Where the bar's dictation is. Written only on the main thread. */
    private sealed interface Stage {
        data object Idle : Stage

        /** The model is being held and the dictation made; [finishAsked] when the person was done meanwhile. */
        class Preparing : Stage {
            lateinit var starting: Job
            var finishAsked = false
        }

        class Listening(val dictation: Dictation, val held: ModelHold) : Stage

        /** What was heard is being written down. */
        class Finishing(val dictation: Dictation, val held: ModelHold) : Stage {
            lateinit var writing: Job
        }
    }

    // its own source
    private val stage = MutableStateFlow<Stage>(Stage.Idle)

    /** The dictation under way as the bar shows it, or null; [now] is the same at this moment. */
    @OptIn(ExperimentalCoroutinesApi::class)
    val shown: Flow<DictationShown?> =
        stage.flatMapLatest { now ->
            now.dictation?.let { dictation -> dictation.state.map { DictationShown(preparing = false, it) } }
                ?: flowOf(now.shown())
        }

    /** [shown] now. */
    val now: DictationShown? get() = stage.value.shown()

    private fun Stage.shown(): DictationShown? =
        when (this) {
            Stage.Idle -> null
            is Stage.Preparing -> DictationShown(preparing = true, DictationState())
            else -> dictation?.let { DictationShown(preparing = false, it.state.value) }
        }

    private val Stage.dictation: Dictation?
        get() =
            when (this) {
                is Stage.Listening -> dictation
                is Stage.Finishing -> dictation
                Stage.Idle, is Stage.Preparing -> null
            }

    /** Starts dictating, once the microphone is allowed; nothing happens while one is under way. */
    fun start() {
        if (stage.value != Stage.Idle || !canDictate()) return
        val preparing = Stage.Preparing()
        stage.value = preparing
        onUsed()
        preparing.starting = scope.launch { prepare(preparing) }
    }

    /** Holds the model and starts the dictation; one that can't start says so and lets the model go. */
    private suspend fun prepare(preparing: Stage.Preparing) {
        val held = holdUncancelled(hold)
        if (held == null) {
            // the load's line says why
            endIf(preparing)
            return
        }
        val dictation =
            try {
                newDictation(held.model, language())
            } catch (e: CancellationException) {
                held.release()
                throw e
            } catch (
                @Suppress("TooGenericExceptionCaught") e: Exception,
            ) {
                // whatever stopped it starting, the held model is let go
                Log.w("DictationComposer", "dictation couldn't start: ${e.javaClass.simpleName}")
                held.release()
                if (endIf(preparing)) problem(uiText(R.string.chat_dictation_not_started))
                return
            }
        // discarded meanwhile, by a tap or by leaving
        if (stage.value !== preparing) {
            held.release()
            return
        }
        stage.value = Stage.Listening(dictation, held)
        dictation.start(
            onFailure = { failure ->
                ifStill(dictation) {
                    problem(line(failure))
                    discard()
                }
            },
            onEnd = { end ->
                ifStill(dictation) {
                    when (end) {
                        ListeningEnd.WriteDown -> finish()

                        // ✓ may have come first: what the model makes of it is then written
                        ListeningEnd.NothingSaid -> if (stage.value is Stage.Listening) discard()
                    }
                }
            },
        )
        if (preparing.finishAsked) finish()
    }

    private fun line(failure: RecordingFailure): UiText =
        when (failure) {
            RecordingFailure.Microphone -> uiText(R.string.common_microphone_not_opened)
            RecordingFailure.Storage -> uiText(R.string.chat_no_room_to_listen)
        }

    /** On the main thread, [act] on what [source] said, unless it has been let go and another may be under way. */
    private fun ifStill(source: Dictation, act: () -> Unit) {
        scope.launch { if (stage.value.dictation === source) act() }
    }

    /** Stops listening and writes the words into the draft, once however often it is asked. */
    fun finish() {
        when (val now = stage.value) {
            is Stage.Preparing -> {
                now.finishAsked = true
            }

            is Stage.Listening -> {
                val finishing = Stage.Finishing(now.dictation, now.held)
                stage.value = finishing
                finishing.writing = scope.launch { write(finishing) }
            }

            Stage.Idle, is Stage.Finishing -> {
                Unit
            }
        }
    }

    private suspend fun write(finishing: Stage.Finishing) {
        val result =
            try {
                finishing.dictation.finish()
            } catch (e: CancellationException) {
                throw e
            } catch (
                @Suppress("TooGenericExceptionCaught") ignored: Exception,
            ) {
                // any failure to finish is a failed transcription
                DictationResult.TranscriptionFailed
            }
        if (!endIf(finishing)) return
        finishing.held.release()
        when (result) {
            is DictationResult.Heard -> if (result.text.isNotBlank()) onText(result.text)

            DictationResult.TranscriptionFailed -> problem(uiText(R.string.chat_not_written_down))

            // the microphone or the recording failed: its own line said so already
            // or it was thrown away, which says nothing
            DictationResult.RecordingFailed, DictationResult.Discarded -> Unit
        }
    }

    /** The screen was left: what was heard goes into the draft; a dictation still getting ready is dropped. */
    fun leave() {
        if (stage.value is Stage.Preparing) discard() else finish()
    }

    /** Stops listening and throws the words away; the model is let go once the transcription has stopped. */
    fun discard() {
        val now = stage.value
        stage.value = Stage.Idle
        when (now) {
            is Stage.Preparing -> {
                now.starting.cancel()
            }

            is Stage.Listening -> {
                stopThenRelease(now.dictation, now.held)
            }

            is Stage.Finishing -> {
                now.writing.cancel()
                stopThenRelease(now.dictation, now.held)
            }

            Stage.Idle -> {
                Unit
            }
        }
    }

    // not in [scope]: the owner may be cleared, its scope already cancelled
    private fun stopThenRelease(dictation: Dictation, held: ModelHold) {
        dictation.cancel().invokeOnCompletion { held.release() }
    }

    /** Back to idle if [from] is still the stage; whether it was. */
    private fun endIf(from: Stage): Boolean {
        if (stage.value !== from) return false
        stage.value = Stage.Idle
        return true
    }
}
