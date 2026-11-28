package com.suhel.llamabro.demo.voice

import com.suhel.llamabro.demo.audio.Levels
import com.suhel.llamabro.demo.audio.SampleSource
import com.suhel.llamabro.demo.audio.VoiceRecorder
import com.suhel.llamabro.demo.audio.blocks
import com.suhel.llamabro.demo.chat.Limit
import com.suhel.llamabro.demo.chat.LimitAction
import com.suhel.llamabro.demo.chat.Limits
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.DelicateCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Voice mode's microphone side (D100, D147, D191): an ear that listens by itself ([startEar]) and decides with a
 * [HandsFreeEar]. Part of [VoiceConversation]'s actor: every call comes from one of its [steps], and what the reader
 * hears comes back as steps too; the microphone is opened and read on [io], and closed once, by the reader, however
 * listening ends. What the session is to hear, a reply to stop, a finished turn and an ear that gave up go back through
 * [callbacks]; [ui] shows the phase, the microphone's level and whether a turn has started.
 */
internal class TurnListener(
    private val scope: CoroutineScope,
    private val steps: Steps,
    private val io: CoroutineDispatcher,
    private val microphone: () -> SampleSource,
    private val limit: MutableStateFlow<Limit?>,
    private val ui: MutableStateFlow<VoiceUi>,
    private val callbacks: Callbacks,
) {
    /** What the listener hands back to the conversation, each inside a step. */
    interface Callbacks {
        /** A block of the person's turn, for the session to hear. */
        fun onAppend(chunk: ShortArray)

        /** Talking over the reply started a turn: the reply stops before the session hears it. */
        suspend fun onInterrupt()

        /** The ear has closed on a turn that is the person's: it goes to the model. */
        suspend fun onTurn(turn: PcmBuffer)

        /** The ear closed with no turn and can't go on, or the microphone was lost: voice mode mutes (D191). */
        suspend fun onGaveUp(why: EarEnd)

        /** What the speaker plays now, in dBFS, for the ear's echo guard; asked on the reader's thread. */
        fun playbackDb(): Double
    }

    /** Why an ear closed without the turn it was waiting for. */
    enum class EarEnd { Quiet, Noise, Lost }

    /** A block as the reader read it, with what the speaker played then: the echo in it is of that, not of later. */
    private class Read(val pcm: ShortArray, val playbackDb: Double)

    // the one word the actor sends the reader: stop after the block being read, which is kept
    private val talking = MutableStateFlow(false)
    private var listening: Job? = null

    /** Voice mode listening by itself (D147); null while nothing listens. */
    private var ear: HandsFreeEar? = null

    // why the ear stopped reading, when it decided to (a long quiet, too much noise) or was told to (a pause, a mute)
    private var gaveUp: EarEnd? = null
    private var closing = false

    /** The room's floor as the last ear heard it, where the next one starts, so speech in its first block counts. */
    private var lastFloorDb: Double? = null

    /** The rate of the microphone the turn is recorded from: its clip's, and the measure of a blip. */
    var rate: Int = 0
        private set

    val isListening: Boolean get() = listening != null

    /**
     * An ear that is not under a reply has heard enough speech to be sure of a turn: the person is talking. A shorter
     * sound (a cough, a knock) is not: a reply that starts under it plays.
     */
    val hasConfirmedTurn: Boolean get() = ear?.let { !it.watching && it.isConfirmed } == true

    /**
     * Listens by itself (D147): the microphone opens, and the ear starts and ends the turn. [watching] a reply being
     * spoken, a turn it hears interrupts the reply. False when the microphone couldn't open ([limit] says why).
     */
    suspend fun startEar(watching: Boolean = false): Boolean {
        val mic = openTurnMicrophone() ?: return false
        val samples = Channel<Read>(Channel.UNLIMITED)
        val heard = HandsFreeEar(floorDb = lastFloorDb)
        heard.watching = watching
        ear = heard
        gaveUp = null
        closing = false
        rate = mic.rate
        talking.value = true
        listening = listen(mic, samples)
        if (!watching) {
            ui.update {
                if (it.micOn) {
                    it.copy(
                        phase = VoiceStage.Listening,
                        level = 0f,
                        hearing = false,
                    )
                } else {
                    it
                }
            }
        }
        scope.launch(steps.dispatcher) {
            for (read in samples) steps.run { hear(heard, read) }.join()
            steps.run { earDone(heard) }
        }
        return true
    }

    /**
     * Muted (D191): a turn the person has said (confirmed) is sent, since its audio is already in the conversation
     * (F194); anything less is dropped; the microphone closes either way. True when a turn was sent: it reaches
     * [Callbacks.onTurn] once the reader has stopped.
     */
    suspend fun mute(): Boolean {
        val heard = ear
        if (heard != null && heard.isConfirmed) {
            // the reader stops after the block it is reading, and the ear sends what it heard
            heard.send()
            for (chunk in heard.flush()) callbacks.onAppend(chunk)
            closing = true
            talking.value = false
            ui.update { it.copy(hearing = false) }
            return true
        }
        stop()
        return false
    }

    /**
     * A reply has started (D191): an ear that is open and not yet under a reply listens under this one from now on,
     * with the echo guard, so the reply's own sound can't start a turn. Anything that opened it between a turn and its
     * reply (an error that ended the wait) is covered.
     */
    fun replyStarted() {
        val watcher = ear?.takeIf { !it.watching } ?: return
        // only an ear opened by an error is open as a reply starts: an interrupting turn's own reply starts after its
        // commit, when its ear is gone (response.created follows a response.create, which follows a commit)
        watcher.dropUnconfirmedTurn()
        watcher.watching = true
        ui.update {
            // a turn that is only a sound so far is not shown as one under the reply
            if (it.phase == VoiceStage.Listening) {
                it.copy(phase = VoiceStage.Thinking, level = 0f, hearing = false)
            } else {
                it
            }
        }
    }

    /** The reply is over: an ear watching it listens on, on the same microphone, and its next turn is the person's. */
    fun replyEnded() {
        val watcher = ear?.takeIf { it.watching } ?: return
        watcher.watching = false
        ui.update { if (it.micOn) it.copy(phase = VoiceStage.Listening, level = 0f, hearing = false) else it }
    }

    /** Ends listening: the reading stops after the block it is reading, and the microphone has closed once it has. */
    suspend fun stop() {
        talking.value = false
        listening?.join()
        listening = null
        ear?.let { lastFloorDb = it.floorDb }
        ear = null
        ui.update { if (it.hearing) it.copy(hearing = false) else it }
    }

    /** One block [heard]: the ear's word on it, and what the session is to hear of it. */
    private suspend fun hear(heard: HandsFreeEar, read: Read) {
        if (ear !== heard) return
        val chunk = read.pcm
        val watching = heard.watching
        // under a reply, the guard needs what the speaker played as the block was read: the echo follows it (D147)
        val playing = if (watching) read.playbackDb else Levels.SILENCE_DB
        // the block read while the turn was ending is part of it, and nothing more is decided
        when (heard.take(chunk, Levels.detectorDb(chunk, chunk.size), playing, talking.value)) {
            HandsFreeEar.Word.Start -> {
                // talking over the reply: it stops, kept as Stop keeps it, before the session hears the new turn
                if (watching) callbacks.onInterrupt()
                ui.update { if (it.micOn) it.copy(phase = VoiceStage.Listening, level = 0f, hearing = true) else it }
            }

            HandsFreeEar.Word.Discard -> {
                ui.update { it.copy(hearing = false) }
            }

            HandsFreeEar.Word.End -> {
                closing = true
                talking.value = false
            }

            HandsFreeEar.Word.Quiet -> {
                gaveUp = EarEnd.Quiet
                closing = true
                talking.value = false
            }

            HandsFreeEar.Word.Noisy -> {
                gaveUp = EarEnd.Noise
                closing = true
                talking.value = false
            }

            HandsFreeEar.Word.Nothing -> {
                Unit
            }
        }
        for (block in heard.flush()) callbacks.onAppend(block)
    }

    /**
     * The ear's microphone has closed: its turn goes to the model; with none, it gave up (a long quiet, noise) or the
     * microphone was lost (another app, a call), and voice mode mutes. A turn heard when the microphone was lost is
     * sent first.
     */
    private suspend fun earDone(heard: HandsFreeEar) {
        if (ear !== heard) return
        ear = null
        lastFloorDb = heard.floorDb
        listening?.join()
        listening = null
        ui.update { if (it.hearing) it.copy(hearing = false) else it }
        val turn = heard.heard()
        if (turn != null) callbacks.onTurn(turn)
        if (turn == null || !closing) callbacks.onGaveUp(gaveUp ?: EarEnd.Lost)
    }

    /** The microphone for a turn; null, with [limit] saying why, when it is refused, taken or at the wrong rate. */
    private suspend fun openTurnMicrophone(): SampleSource? {
        val mic = openMicrophone() ?: return null
        if (mic.rate != INPUT_RATE) {
            // the session was told the rate before the microphone opened: audio at another would play wrong
            mic.close()
            limit.value =
                Limit(
                    "This phone's microphone records at a rate voice mode can't take.",
                    LimitAction.Dismiss,
                    "Got it",
                    dismissible = true,
                )
            return null
        }
        return mic
    }

    /** The microphone, opened on [io], or null with [limit] saying why it couldn't be (refused, or taken by a call). */
    private suspend fun openMicrophone(): SampleSource? {
        var opened: SampleSource? = null
        var refused = false
        try {
            // no timeout: opening the microphone returns or throws, and a bound would only leak it
            withContext(io + NonCancellable) {
                try {
                    opened = microphone()
                } catch (ignored: Exception) {
                    refused = true
                }
            }
        } catch (e: CancellationException) {
            opened?.close()
            throw e
        }
        if (refused) limit.value = Limits.microphone(forVoiceMode = true)
        return opened
    }

    /**
     * Reads [mic] on [io] until the turn ends (the block being read then is kept) or the microphone does: each block
     * goes to [samples], with what the speaker plays as it is read. Started ATOMIC: cancelled before it runs (the
     * session ending), it still takes the microphone over and closes it.
     */
    @OptIn(DelicateCoroutinesApi::class)
    private fun listen(mic: SampleSource, samples: Channel<Read>): Job =
        scope.launch(io, start = CoroutineStart.ATOMIC) {
            try {
                mic.blocks(io) { talking.value }.collect { chunk ->
                    samples.trySend(Read(chunk, callbacks.playbackDb()))
                    val level = VoiceRecorder.level(chunk, chunk.size)
                    ui.update { if (it.phase == VoiceStage.Listening) it.copy(level = level) else it }
                }
            } finally {
                samples.close()
            }
        }

    companion object {
        /** The rate the session is told the person's audio comes at: the phone's microphone's (D76). */
        const val INPUT_RATE = 16_000
    }
}
