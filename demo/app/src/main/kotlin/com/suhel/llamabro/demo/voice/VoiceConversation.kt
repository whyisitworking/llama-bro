package com.suhel.llamabro.demo.voice

import com.suhel.llamabro.LlamaBroException
import com.suhel.llamabro.audio.VoiceEvent
import com.suhel.llamabro.audio.VoiceSession
import com.suhel.llamabro.demo.audio.Levels
import com.suhel.llamabro.demo.audio.MILLIS_PER_SECOND
import com.suhel.llamabro.demo.audio.SampleSource
import com.suhel.llamabro.demo.audio.SessionFocus
import com.suhel.llamabro.demo.audio.SpeechOutput
import com.suhel.llamabro.demo.audio.VoiceRecorder
import com.suhel.llamabro.demo.audio.Wav
import com.suhel.llamabro.demo.audio.levelsOf
import com.suhel.llamabro.demo.chat.Instructions
import com.suhel.llamabro.demo.chat.Limit
import com.suhel.llamabro.demo.chat.LimitAction
import com.suhel.llamabro.demo.chat.Limits
import com.suhel.llamabro.demo.chat.ModelHold
import com.suhel.llamabro.demo.chat.holdUncancelled
import com.suhel.llamabro.demo.chat.key
import com.suhel.llamabro.demo.data.AudioStore
import com.suhel.llamabro.demo.data.ChatRepository
import com.suhel.llamabro.demo.data.MessageChange
import com.suhel.llamabro.demo.data.MessageKind
import com.suhel.llamabro.demo.data.MessageState
import com.suhel.llamabro.demo.data.NewMessage
import com.suhel.llamabro.demo.data.NewVoice
import com.suhel.llamabro.demo.data.SettingsRepository
import com.suhel.llamabro.hub.HfModel
import com.suhel.llamabro.voiceSession
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.IOException

/** Where a voice conversation is (D100, D191). */
enum class VoiceStage {
    /** The model is loading and the session opening. */
    Opening,

    /** The microphone is open and no reply is in flight. */
    Listening,

    /** A turn was sent and the reply hasn't started to play. */
    Thinking,

    /** The reply is playing. */
    Speaking,

    /** Nothing is in flight and the microphone is closed: muted, or the session is closed (left the screen). */
    Idle,
}

/** Why the microphone is off (D191): the person muted it, or voice mode did and says why. */
enum class MicOff { You, Quiet, Noise, Problem }

/**
 * What voice mode shows (D100, D191): the phase, the orb's level, the person's last words, the reply's caption and the
 * microphone: on, or off for [mutedBy]. `phase == Listening` implies [micOn], and `hearing` implies
 * `phase == Listening`.
 */
data class VoiceUi(
    val phase: VoiceStage = VoiceStage.Opening,
    val level: Float = 0f,
    val userWords: String? = null,
    val caption: String = "",
    /** The voice the model speaks with, once the session has opened. */
    val voice: String? = null,
    /** Why the microphone is off (D191), or null while it is on. */
    val mutedBy: MicOff? = null,
    /** The ear has heard a turn start (speech), so a pause will send it. */
    val hearing: Boolean = false,
) {
    /** The microphone toggle as the person sees it (D191): derived from [mutedBy], so the two can't disagree. */
    val micOn: Boolean get() = mutedBy == null
}

/**
 * One chat's voice mode (D100, D191): a spoken conversation with [key]'s model through the SDK's voice session (D98),
 * with one microphone. While it is on, voice mode listens by itself (D147): a pause sends the turn, and talking over a
 * reply stops it. Each turn is saved to its chat with [append] as an ordinary message: the person's as a voice
 * message whose text is its caption (D99), the reply as its text with its speech. The session opens on [open] and again
 * on coming back after [pause] (leaving the screen) when the microphone is on; [close] ends it for good.
 *
 * An actor ([Steps]): every change of state is a step on one thread of [dispatcher], run to its end one at a time and
 * in the order asked, so a mute that comes while the model is still loading waits for the opening before it. The
 * session's events, the captions and the player's end come in as steps too. The microphone side is a [TurnListener]
 * in the same actor. The microphone and the speaker block, so they run on [io] and hand their results back.
 * [microphone] and [speech] open the phone's audio, under [focus], which the session holds from its opening to its end
 * (D147); tests pass their own.
 */
@Suppress("LongParameterList", "TooManyFunctions") // seams the tests replace, passed in; an actor: one function a step
class VoiceConversation(
    /** Stores a row in the chat and returns its id; the first one creates a new chat (D220). */
    private val append: suspend (NewMessage) -> Long,
    private val key: HfModel,
    private val name: String,
    private val hold: suspend (slots: Int, limit: MutableStateFlow<Limit?>) -> ModelHold?,
    private val settings: SettingsRepository,
    private val chats: ChatRepository,
    private val audio: AudioStore,
    private val microphone: () -> SampleSource,
    private val speech: (rate: Int) -> SpeechOutput,
    private val scope: CoroutineScope,
    dispatcher: CoroutineDispatcher,
    private val io: CoroutineDispatcher = Dispatchers.IO,
    private val clock: () -> Long = System::currentTimeMillis,
    private val focus: SessionFocus = SessionFocus.None,
) {
    private val steps = Steps(scope, dispatcher)
    private val confined = steps.dispatcher

    // external event: the speech session's phases, levels and captions
    private val _ui = MutableStateFlow(VoiceUi())
    val ui: StateFlow<VoiceUi> = _ui.asStateFlow()

    /**
     * Why voice mode can't go on (the model didn't load, the microphone was refused), with its way out. An outside
     * event: the session's failures, and the load's, which the engine writes.
     */
    val limit = MutableStateFlow<Limit?>(null)

    private var held: ModelHold? = null

    // the hold's owner in [scope]: a step that would end the session may never run (the scope cancelled while it waits
    // its turn), and the model must still be let go when the scope ends (F195)
    private var holding: Job? = null
    private var session: VoiceSession? = null
    private var events: Job? = null

    // read by the microphone's reader too, for the echo guard
    @Volatile private var output: SpeechOutput? = null

    // the person's intent for the microphone (D191): on when voice mode opens, kept across leaving the screen. It is
    // the view's own flag, one atomic value with the phase, and read by every step, so a session that finishes
    // opening after a mute opens no microphone
    private val micWanted: Boolean get() = _ui.value.micOn

    // a turn was committed and its reply hasn't started; and a stop that came in that gap, cancelling the reply as it
    // starts
    private var awaiting = false
    private var cancelOnStart = false

    // a reply is being waited for or made: nothing else is in flight until it is over
    private val replying: Boolean get() = reply != null || awaiting

    private val isOpen: Boolean get() = session != null && !closed

    private val listener =
        TurnListener(
            scope,
            steps,
            io,
            microphone,
            limit,
            _ui,
            object : TurnListener.Callbacks {
                override fun onAppend(chunk: ShortArray) {
                    session?.append(chunk)
                }

                override suspend fun onInterrupt() = endReply()

                override suspend fun onTurn(turn: PcmBuffer) = sendTurn(turn)

                override suspend fun onGaveUp(why: TurnListener.EarEnd) {
                    val reason =
                        when (why) {
                            TurnListener.EarEnd.Quiet -> {
                                MicOff.Quiet
                            }

                            TurnListener.EarEnd.Noise -> {
                                MicOff.Noise
                            }

                            TurnListener.EarEnd.Lost -> {
                                // not a retry: nothing is wrong with the app, someone else has the microphone
                                limit.value = Limits.microphoneTaken()
                                MicOff.Problem
                            }
                        }
                    mute(reason)
                }

                override fun playbackDb(): Double = output?.let { VoiceRecorder.levelDb(it.level) } ?: Levels.SILENCE_DB
            },
        )

    private var reply: Reply? = null
    private var meter: Job? = null
    private var closed = false

    /** Captions of the person's turns while the session is open and captions are on (D109). */
    private var captions: TurnCaptions? = null

    /** The reply being made: its id, what it said, its speech so far and its playback. */
    private class Reply(val id: String) {
        val text = StringBuilder()
        val pcm = PcmBuffer()
        var playback: Channel<ShortArray>? = null
        var player: Job? = null
        var saved = false

        /** Its [VoiceEvent.ReplyDone] came: the server has finished it, so there is nothing to cancel. */
        var done = false
    }

    /** Opens the session, and listens when the microphone is on (D191). */
    fun open() {
        steps.run { if (ensureSession()) listenAgain() }
    }

    /**
     * The microphone toggle (D191). Shown at once, even while the model loads; the steps that follow read the intent,
     * so a session that opens after a mute opens no microphone. Muting closes the microphone: a turn already heard as
     * speech is sent (F194), a shorter one dropped, a reply in flight plays on. Unmuting listens again, and under a
     * reply being spoken arms talking over it. Muting twice or unmuting twice does nothing the second time.
     */
    fun setMic(on: Boolean) {
        // a tap after a microphone problem is a retry
        if (on && _ui.value.mutedBy == MicOff.Problem) limit.value = null
        _ui.update {
            when {
                on -> {
                    it.copy(mutedBy = null)
                }

                // the ear is about to close: listening is over for the view now, the step below says what comes next
                it.phase == VoiceStage.Listening -> {
                    it.copy(mutedBy = MicOff.You, phase = VoiceStage.Idle, level = 0f, hearing = false)
                }

                else -> {
                    it.copy(mutedBy = MicOff.You)
                }
            }
        }
        // a tap that a later tap has undone is stale by the time its step runs: only the last intent acts
        steps.run {
            if (micWanted == on) {
                if (on) unmute() else mute(MicOff.You)
            }
        }
    }

    /**
     * The line's button: the line goes; if the microphone was off for a problem it is on again and the session opens
     * again if it had closed (D191). A line the microphone has nothing to do with leaves it as it is.
     */
    fun retry() {
        limit.value = null
        if (_ui.value.mutedBy == MicOff.Problem) {
            setMic(true)
            open()
        }
    }

    /** A line with nothing to retry (a note, "Got it"): it goes, and nothing else changes. */
    fun dismissLimit() {
        limit.value = null
    }

    /** The microphone off, for [reason]: the person's tap, or voice mode's own, which says why (D191). */
    private suspend fun mute(reason: MicOff) {
        _ui.update {
            // the ear is about to close: listening is over for the view now
            if (it.phase == VoiceStage.Listening) {
                it.copy(mutedBy = reason, hearing = false, phase = VoiceStage.Idle, level = 0f)
            } else {
                it.copy(mutedBy = reason, hearing = false)
            }
        }
        if (listener.mute()) {
            // the turn the mute sent is the reply being waited for
            awaiting = true
            _ui.update { it.copy(phase = VoiceStage.Thinking, level = 0f) }
        } else {
            settle()
        }
    }

    /** The microphone on again: the session opened if it had closed, then listening, or the ear under a reply. */
    private suspend fun unmute() {
        if (!ensureSession()) return
        val r = reply
        when {
            r != null -> {
                if (r.player != null && !listener.isListening) openEar(watching = true)
            }

            !awaiting -> {
                listenAgain()
            }
        }
    }

    /** Listens for the next turn, if the microphone is on and nothing is in flight; Idle when that is not so. */
    private suspend fun listenAgain() {
        if (!isOpen) return
        if (micWanted && !replying && !listener.isListening) openEar(watching = false)
        settle()
    }

    /** An ear opened; a microphone that can't be opened mutes, with the limit line saying why. */
    private suspend fun openEar(watching: Boolean) {
        if (!listener.startEar(watching)) mute(MicOff.Problem)
    }

    /**
     * Nothing in flight: the phase follows the ear, Listening while one is open (with the mic on) and Idle when none
     * is. Total, so a tap that was undone before its step ran can't leave the view saying Idle over an open ear.
     */
    private fun settle() {
        if (replying) return
        val listens = listener.isListening
        _ui.update {
            when {
                listens && it.micOn && it.phase != VoiceStage.Listening -> {
                    it.copy(
                        phase = VoiceStage.Listening,
                        level = 0f,
                    )
                }

                listens -> {
                    it
                }

                else -> {
                    it.copy(phase = VoiceStage.Idle, level = 0f, hearing = false)
                }
            }
        }
    }

    /** A turn heard: saved to the chat and committed, so the model answers; a blip's worth is nothing to send. */
    private suspend fun sendTurn(samples: PcmBuffer) {
        if (samples.size * MILLIS_PER_SECOND < MIN_TURN_MILLIS * listener.rate) {
            listenAgain()
            return
        }
        awaiting = true
        // a turn whose recording can't be kept (the disk is full) still goes to the model; the chat says so
        saveClip(samples, listener.rate)?.let { voice ->
            val row = append(NewMessage(MessageKind.User, "", sentAt = clock(), voice = voice))
            captions?.add(row, audio.file(voice.name))
        }
        _ui.update {
            it.copy(phase = VoiceStage.Thinking, level = 0f, userWords = null, caption = "", hearing = false)
        }
        session?.commit()
    }

    /** Back on the screen (D191): voice mode listens again if the microphone was on; muted, it stays closed. */
    fun resume() {
        steps.run { if (micWanted && ensureSession()) listenAgain() }
    }

    /**
     * The llama (D191): the reply ends where it is, kept as Stop keeps a written one; one that has not started yet is
     * cancelled as it starts. A no-op when nothing is in flight.
     */
    fun stopReply() {
        steps.run {
            when {
                reply != null -> {
                    endReply()
                }

                awaiting -> {
                    awaiting = false
                    cancelOnStart = true
                }
            }
            listenAgain()
        }
    }

    /**
     * Leaving the screen (Home, a call, the lock, D100): recording and playback stop, and the session closes and lets
     * the model go. The microphone's intent is kept: coming back listens again if it was on (D191).
     */
    fun pause() {
        steps.run { endSession() }
    }

    /** Voice mode closes: as [pause], for good. */
    fun close() {
        steps.run {
            closed = true
            endSession()
        }
    }

    /** The session, opened (and the model held) if it isn't; false when it couldn't be, which mutes with the line. */
    private suspend fun ensureSession(): Boolean {
        if (closed) return false
        if (session != null) return true
        _ui.update { it.copy(phase = VoiceStage.Opening, level = 0f) }
        if (openSession()) return true
        mute(MicOff.Problem)
        return false
    }

    private suspend fun openSession(): Boolean {
        limit.value = null
        val now = settings.settings.first()
        val lease = holdUncancelled { hold(if (now.voice.captionYou) 2 else 1, limit) } ?: return false
        val info = lease.model.info
        val voice = now.voice.name?.takeIf { it in info.voices } ?: info.voices.firstOrNull()
        val opened =
            try {
                lease.model.voiceSession {
                    this.voice = voice
                    language = SPOKEN_LANGUAGE
                    instructions =
                        listOfNotNull(INSTRUCTION, Instructions.system(now.instructionsAbout, now.instructionsStyle))
                            .joinToString("\n\n")
                    maxOutputTokens = MAX_REPLY_TOKENS
                    // the microphone opens after the session, so its rate is checked against this one then
                    inputSampleRate = TurnListener.INPUT_RATE
                }
            } catch (e: CancellationException) {
                lease.release()
                throw e
            } catch (expected: LlamaBroException) {
                lease.release()
                limit.value = Limit("Voice couldn't start.", LimitAction.Retry, "Retry")
                return false
            }
        held = lease
        holding = keep(lease)
        session = opened
        // before the speaker is made: it plays as a call's voice, so the phone's echo cancellation can take it out of
        // the microphone under it (D147, D191)
        focus.take(communication = true)
        if (now.voice.captionYou) {
            captions =
                TurnCaptions(lease.model, scope, confined) { row, text ->
                    steps.run { onCaption(opened, row, text) }.join()
                }
        }
        output = speech(opened.outputSampleRate ?: OUT_RATE)
        _ui.update { it.copy(voice = voice) }
        events = collectEvents(opened)
        return true
    }

    /** The session's events, one at a time and each a step; the session's end, a step that ends it here too. */
    private fun collectEvents(opened: VoiceSession): Job =
        scope.launch(confined) {
            try {
                // one event at a time, each a step: a session that has ended since takes none of them
                opened.events.collect { event -> steps.run { if (session === opened) onEvent(event) }.join() }
            } catch (expected: LlamaBroException) {
                // the model was closed under the session: it ends here too, as below
            }
            steps.run {
                if (session === opened) {
                    // the server ended it: this collector is done, so it mustn't be cancelled while it tidies up
                    events = null
                    // the microphone must not say On over nothing (D191), even when ending the session failed: it
                    // mutes, and Retry opens a new session. What ending it threw stays the error reported.
                    try {
                        endSession()
                    } catch (
                        @Suppress("TooGenericExceptionCaught") e: Throwable,
                    ) {
                        try {
                            stoppedTalking()
                        } catch (
                            @Suppress("TooGenericExceptionCaught") also: Throwable,
                        ) {
                            e.addSuppressed(also)
                        }
                        throw e
                    }
                    stoppedTalking()
                }
            }
        }

    /** The server ended the session: unless voice mode is closing, the microphone mutes and the line says why. */
    private suspend fun stoppedTalking() {
        if (closed) return
        limit.value = Limit("$name stopped talking. Try again.", LimitAction.Retry, "Retry")
        mute(MicOff.Problem)
    }

    private suspend fun onEvent(event: VoiceEvent) {
        when (event) {
            is VoiceEvent.TurnCommitted -> Unit
            is VoiceEvent.ReplyStarted -> onReplyStarted(event)
            is VoiceEvent.ReplyText -> onReplyText(event)
            is VoiceEvent.ReplyAudio -> onReplyAudio(event)
            is VoiceEvent.ReplyDone -> onReplyDone(event)
            is VoiceEvent.Error -> onError()
            is VoiceEvent.Other -> Unit
        }
    }

    /**
     * The person's words, captioned: kept as their voice message's text, and shown under the logo while the session
     * they were said in ([from]) is still the one open.
     */
    private suspend fun onCaption(from: VoiceSession, row: Long, text: String) {
        if (text.isNotEmpty()) chats.update(row, MessageChange(text = text))
        if (session === from) _ui.update { it.copy(userWords = text.ifEmpty { null }) }
    }

    private suspend fun onReplyStarted(event: VoiceEvent.ReplyStarted) {
        reply = Reply(event.replyId)
        if (cancelOnStart) {
            // stopped while it was being made (D191): it is cancelled now, and saves nothing of what it had not said
            cancelOnStart = false
            endReply()
            listenAgain()
        } else if (listener.hasConfirmedTurn) {
            // the person had been talking before the reply began: that is talking over it, so the reply that starts
            // is stopped, kept as a stopped one is, and their turn goes on
            awaiting = false
            endReply()
        } else {
            awaiting = false
            listener.replyStarted()
        }
    }

    private fun onReplyText(event: VoiceEvent.ReplyText) {
        val r = reply ?: return
        r.text.append(event.delta)
        _ui.update { it.copy(caption = r.text.toString()) }
    }

    private fun onReplyAudio(event: VoiceEvent.ReplyAudio) {
        val r = reply ?: return
        r.pcm.add(event.pcm)
        if (r.playback == null) startPlayback(r)
        r.playback?.trySend(event.pcm)
    }

    private suspend fun onReplyDone(event: VoiceEvent.ReplyDone) {
        val r = reply ?: return
        r.done = true
        if (r.text.isEmpty()) r.text.append(event.text)
        r.playback?.close()
        saveReply(r, stopped = event.cancelled)
        if (r.player == null) {
            finishReply(r)
            listenAgain()
        }
    }

    /**
     * An error ends the wait for a reply, and says so; voice mode listens again for the next try if the microphone is
     * on. (An empty commit, which upstream refuses with its own error, can't come from here: a turn is committed only
     * after its audio was appended, and the SDK asks for no reply after a commit with none.)
     */
    private suspend fun onError() {
        limit.value = Limit("Voice couldn't answer that.", LimitAction.Retry, "Retry")
        awaiting = false
        cancelOnStart = false
        listenAgain()
    }

    /** The reply's speech plays as it arrives, on [io]; the logo follows what plays. */
    private fun startPlayback(r: Reply) {
        val out = output ?: return
        val queue = Channel<ShortArray>(Channel.UNLIMITED)
        r.playback = queue
        _ui.update { it.copy(phase = VoiceStage.Speaking) }
        meter =
            scope.launch(confined) {
                while (isActive) {
                    _ui.update { if (it.phase == VoiceStage.Speaking) it.copy(level = out.level) else it }
                    delay(METER_MILLIS)
                }
            }
        r.player =
            scope.launch(io) {
                var first = true
                for (pcm in queue) {
                    ensureActive() // a stopped reply plays nothing more of what was queued
                    out.write(pcm)
                    if (first) {
                        // the ear opens once the speaker plays, so the guard learns from the reply's first words
                        first = false
                        steps.run {
                            if (watchesUnder(r)) openEar(watching = true)
                        }
                    }
                }
                out.drain()
                steps.run {
                    finishReply(r)
                    listenAgain()
                }
            }
    }

    /** The ear under [r] opens once the speaker plays: when voice mode is open with the mic on and nothing listens. */
    private fun watchesUnder(r: Reply): Boolean = reply === r && isOpen && micWanted && !listener.isListening

    /**
     * The reply has been made and spoken (or stopped): the ear that listened under it listens on, and what is next is
     * the caller's [listenAgain].
     */
    private fun finishReply(r: Reply) {
        if (reply !== r) return
        reply = null
        meter?.cancel()
        meter = null
        listener.replyEnded()
    }

    /** Ends the reply being made or spoken: what it said so far is kept, marked as stopped. */
    private suspend fun endReply() {
        val r = reply ?: return
        // a reply the server has finished is only playing out: a cancel would reach nothing
        if (!r.done) session?.cancelReply()
        // drop the speech still queued (close would play it out), stop the player, then the track: stopping it
        // releases a write blocked on a full buffer. A write that slipped in before the player saw its cancel would
        // take audio focus again, so the track is stopped once more after the player has ended.
        r.playback?.cancel()
        r.player?.cancel()
        output?.stop()
        r.player?.join()
        output?.stop()
        try {
            saveReply(r, stopped = true)
        } finally {
            // a reply the store refused is still over: nothing may wait on it
            finishReply(r)
        }
    }

    private suspend fun saveReply(r: Reply, stopped: Boolean) {
        if (r.saved || (r.text.isEmpty() && r.pcm.size == 0)) return
        r.saved = true
        val rate = session?.outputSampleRate ?: OUT_RATE
        val voice = if (r.pcm.size > 0) saveClip(r.pcm, rate) else null
        append(
            NewMessage(
                MessageKind.Assistant,
                r.text.toString().trim(),
                modelKey = key.toString(),
                state = if (stopped) MessageState.Stopped else MessageState.Done,
                sentAt = clock(),
                voice = voice,
            ),
        )
    }

    /** Ends the session: the turn being recorded is dropped, the reply stops, and the model is let go. */
    private suspend fun endSession() {
        try {
            listener.stop()
            endReply()
        } finally {
            // the session ends even when saving its reply fails or the step is cancelled at a join (F195)
            awaiting = false
            cancelOnStart = false
            try {
                events?.cancel()
                events = null
                session?.close()
                session = null
                val out = output
                output = null
                // a player cancelled but not yet ended may still be writing, and a track must not be released under a
                // write: it closes once the player has ended (at once when it has)
                reply?.player?.invokeOnCompletion { out?.close() } ?: out?.close()
                focus.release()
                captions?.close()
                captions = null
            } finally {
                // after the session is closed, so the model isn't closed under it; and even when a close throws (F195)
                held?.release()
                held = null
                holding?.cancel()
                holding = null
                _ui.update { it.copy(phase = VoiceStage.Idle, level = 0f, hearing = false) }
            }
        }
    }

    /**
     * [lease] released when the session ends or [scope] does, even when no step is left to end it: one cancelled before
     * it starts never runs (F195). UNDISPATCHED runs its body even in a cancelled scope, here up to the first
     * suspension, so its `finally` runs.
     */
    private fun keep(lease: ModelHold): Job =
        scope.launch(start = CoroutineStart.UNDISPATCHED) {
            try {
                awaitCancellation()
            } finally {
                lease.release()
            }
        }

    /**
     * A clip in the [AudioStore] as a 16-bit mono WAV at [rate], with its length and the bubble's levels, written on
     * [io]; null, with [limit] saying so, when it can't be written.
     */
    private suspend fun saveClip(pcm: PcmBuffer, rate: Int): NewVoice? =
        try {
            withContext(io) {
                val samples = pcm.toArray()
                val name = audio.newName()
                val file = audio.file(name)
                // the store's folder exists only once something was recorded: voice mode may be the first
                file.parentFile?.mkdirs()
                file.writeBytes(Wav.file(Wav.bytes(samples), rate))
                NewVoice(
                    name,
                    samples.size * MILLIS_PER_SECOND / rate,
                    VoiceRecorder.peaks(levelsOf(samples, rate), VoiceRecorder.BUBBLE_LEVELS),
                )
            }
        } catch (expected: IOException) {
            limit.value =
                Limit("This turn couldn't be kept in the chat. Free some space.", LimitAction.Dismiss, "Got it")
            null
        }

    companion object {
        /**
         * What the model is told to be (D100, D189). LFM3-Omni's card recommends "Respond with interleaved text and
         * audio." for a spoken conversation, and F167 found that prompt worth sending. Upstream always prepends its own
         * "Speak in … voice." line, a text-to-speech cue, so the card's prompt follows it rather than leads; with
         * only an answering line after that cue the model read the question back (F166). The second line says what to
         * do with what is heard: a bare answer-the-question line gave a greeting or a statement nothing to do. The
         * custom instructions follow it.
         */
        const val INSTRUCTION =
            "Respond with interleaved text and audio.\n" +
                "You are a helpful voice assistant. Reply to what the user says, in your own words, as in a " +
                "conversation. Never repeat their words back."

        /** A cap on a reply (about a minute of speech, F170), against one that runs on (F166, F167). */
        const val MAX_REPLY_TOKENS = 1024

        /**
         * Voice mode speaks English (D189), whatever the phone's language: the instruction and the app are English, and
         * the tail-guard sweep (`research/voice/tail-guard-sweep.md`) read the question back whenever an English
         * instruction met another spoken language. Upstream turns the code into "Speak in English".
         */
        const val SPOKEN_LANGUAGE = "en"

        private const val OUT_RATE = 24_000

        /** Under a fifth of a second is a blip, not something said. */
        private const val MIN_TURN_MILLIS = 200L

        private const val METER_MILLIS = 50L
    }
}

/** 16-bit samples gathered chunk by chunk. */
internal class PcmBuffer {
    private val chunks = mutableListOf<ShortArray>()
    var size = 0
        private set

    /** The chunks, in the order they came. */
    val blocks: List<ShortArray> get() = chunks

    fun add(chunk: ShortArray) {
        chunks += chunk
        size += chunk.size
    }

    fun toArray(): ShortArray {
        val out = ShortArray(size)
        var at = 0
        for (c in chunks) {
            c.copyInto(out, at)
            at += c.size
        }
        return out
    }
}
