package com.suhel.llamabro.demo.voice

import com.suhel.llamabro.demo.eventually
import com.suhel.llamabro.demo.letAWrongActionLand
import com.suhel.llamabro.demo.runtime.Limits
import com.suhel.llamabro.demo.runtime.VoiceLimits
import com.suhel.llamabro.demo.text.english
import com.suhel.llamabro.demo.text.englishOrNull
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

/** Voice mode's one microphone (D191): listening by itself, muting, auto-muting and leaving (D147). */
class MicVoiceTest : MicVoiceFixture() {
    @Test fun theMicIsOnWhenVoiceModeOpensAndListensOnceTheSessionIsOpen() =
        runBlocking {
            val (_, voice) = conversation()
            assertEquals(VoiceStage.Opening, voice.ui.value.phase)
            assertTrue(voice.ui.value.micOn)
            assertNull(voice.ui.value.mutedBy)
            voice.open()
            listening(voice)
            letAWrongActionLand()
            assertEquals(1, mic.opens.get())
            assertTrue(voice.ui.value.micOn)
            voice.close()
        }

    @Test fun aTurnEndsAtThePauseAfterSpeechAndItListensAgain() =
        runBlocking {
            fake.voiceReply { text("Hi.") }
            quietCaptions()
            val (chatId, voice) = conversation()
            mic.script(QUIET, 6)
            mic.script(SPEECH, 10)
            mic.script(QUIET, 60)
            voice.open()
            eventually("the turn is sent and answered") { rows(chatId).size == 2 }
            assertEquals(1, commits())
            // the quiet before the speech, the speech and the pause that ended it, and the block read as it ended: not
            // the quiet the microphone read on ahead of the steps, which runs to 76 blocks
            val clip = rows(chatId)[0].voice!!
            assertTrue("${clip.millis}", clip.millis in 34 * BLOCK..36 * BLOCK)
            listening(voice, opens = 2)
            assertFalse(voice.ui.value.hearing)
            voice.close()
        }

    @Test fun noiseAloneStartsNoTurn() =
        runBlocking {
            quietCaptions()
            fake.voiceReply { text("Hi.") }
            val (chatId, voice) = conversation()
            // three seconds of a room wavering by 2 dB, then speech over it and the room again
            repeat(30) {
                mic.script(NOISE, 1)
                mic.script(LOUDER_NOISE, 1)
            }
            mic.script(OVER_NOISE, 10)
            mic.script(NOISE, 20)
            voice.open()
            eventually("the turn is sent") { rows(chatId).size == 2 }
            assertEquals(1, commits())
            // the turn began with the speech: what was kept before it, the speech, the room after; none of the wait
            val clip = rows(chatId)[0].voice!!
            assertTrue("${clip.millis}", clip.millis <= (BEFORE_BLOCKS + 5 + 20) * BLOCK)
            voice.close()
        }

    @Test fun mutingWhileTheModelLoadsShowsAtOnceAndOpensNoMicrophone() =
        runBlocking {
            val gate = CompletableDeferred<Unit>()
            loadGate = gate
            val (_, voice) = conversation()
            voice.open()
            voice.setMic(false)
            // at once, while the model is still loading
            assertFalse(voice.ui.value.micOn)
            assertEquals(MicOff.You, voice.ui.value.mutedBy)
            assertEquals(VoiceStage.Opening, voice.ui.value.phase)
            gate.complete(Unit)
            eventually("open, and idle") { voice.ui.value.voice != null && voice.ui.value.phase == VoiceStage.Idle }
            letAWrongActionLand()
            assertEquals(0, mic.opens.get())
            assertEquals(MicOff.You, voice.ui.value.mutedBy)
            voice.close()
        }

    @Test fun unmutingWhileTheModelLoadsListensOnceReady() =
        runBlocking {
            val gate = CompletableDeferred<Unit>()
            loadGate = gate
            val (_, voice) = conversation()
            voice.open()
            voice.setMic(false)
            voice.setMic(true)
            assertTrue(voice.ui.value.micOn)
            gate.complete(Unit)
            listening(voice)
            letAWrongActionLand()
            assertEquals(1, mic.opens.get())
            voice.close()
        }

    @Test fun mutingWhileListeningClosesTheMicrophoneAndSendsNothing() =
        runBlocking {
            val (chatId, voice) = conversation()
            val broken = watchInvariants(voice)
            voice.open()
            listening(voice)
            voice.setMic(false)
            eventually("closed and idle") { mic.closes.get() == 1 && voice.ui.value.phase == VoiceStage.Idle }
            assertEquals(MicOff.You, voice.ui.value.mutedBy)
            assertEquals(0, commits())
            assertEquals(0, appends())
            assertTrue(rows(chatId).isEmpty())
            assertEquals(emptyList<String>(), broken)
            voice.close()
        }

    @Test fun mutingBeforeATurnIsConfirmedDropsIt() =
        runBlocking {
            val (chatId, voice) = conversation()
            val broken = watchInvariants(voice)
            // speech that starts a turn (250 ms) and stops short of the 300 ms that makes it the person's
            mic.script(QUIET, 6)
            mic.script(SPEECH, 5)
            val gate = CountDownLatch(1)
            mic.gate = gate
            voice.open()
            eventually("a turn has started") { voice.ui.value.hearing }
            voice.setMic(false)
            gate.countDown()
            eventually("closed and idle") { mic.closes.get() == 1 && voice.ui.value.phase == VoiceStage.Idle }
            assertEquals(0, appends())
            assertEquals(0, commits())
            assertTrue(rows(chatId).isEmpty())
            assertEquals(emptyList<String>(), broken)
            voice.close()
        }

    @Test fun mutingMidTurnSendsWhatWasHeardAndTheReplyPlaysWithNoEar() =
        runBlocking {
            quietCaptions()
            fake.voiceReply { text("Hi.") }
            val saved = AtomicInteger()
            val replyGate = CompletableDeferred<Unit>()
            dao.beforeInsertMessage = { if (saved.incrementAndGet() == 2) replyGate.await() }
            val (chatId, voice) = conversation()
            val broken = watchInvariants(voice)
            mic.script(QUIET, 6)
            mic.script(SPEECH, 10)
            mic.script(QUIET, 3)
            val gate = CountDownLatch(1)
            mic.gate = gate
            voice.open()
            // the session hears the turn once its speech stands out from its own floor: the breath after it
            eventually("the turn is heard") { appends() == 19 }
            voice.setMic(false)
            gate.countDown()
            // the turn is the person's: sent, the reply being waited for, with the microphone off
            eventually("thinking, muted") {
                voice.ui.value.phase == VoiceStage.Thinking && !voice.ui.value.micOn && commits() == 1
            }
            assertEquals(1, mic.closes.get())
            assertEquals(MicOff.You, voice.ui.value.mutedBy)
            replyGate.complete(Unit)
            eventually("the reply is saved") { rows(chatId).size == 2 }
            assertTrue(rows(chatId)[0].voice != null)
            eventually("idle") { voice.ui.value.phase == VoiceStage.Idle }
            assertEquals(1, mic.opens.get())
            assertEquals(1, commits())
            assertEquals(emptyList<String>(), broken)
            voice.close()
        }

    @Test fun mutingWhileThinkingLetsTheReplyPlayAndOpensNoEar() =
        runBlocking {
            quietCaptions()
            fake.voiceReply { text("Hi.") }
            val saved = AtomicInteger()
            val replyGate = CompletableDeferred<Unit>()
            dao.beforeInsertMessage = { if (saved.incrementAndGet() == 2) replyGate.await() }
            val (chatId, voice) = conversation()
            val broken = watchInvariants(voice)
            voice.open()
            say()
            // the reply is made and being saved; it has not started to play
            eventually("thinking") { voice.ui.value.phase == VoiceStage.Thinking && saved.get() == 2 }
            voice.setMic(false)
            replyGate.complete(Unit)
            eventually("the reply is saved") { rows(chatId).size == 2 }
            eventually("idle") { voice.ui.value.phase == VoiceStage.Idle }
            letAWrongActionLand()
            assertEquals(1, mic.opens.get())
            assertEquals(MicOff.You, voice.ui.value.mutedBy)
            assertEquals(emptyList<String>(), broken)
            voice.close()
        }

    @Test fun muteTwiceClosesOnce() =
        runBlocking {
            val (_, voice) = conversation()
            voice.open()
            listening(voice)
            voice.setMic(false)
            voice.setMic(false)
            eventually("closed") { mic.closes.get() == 1 }
            letAWrongActionLand()
            assertEquals(1, mic.closes.get())
            assertEquals(VoiceStage.Idle, voice.ui.value.phase)
            voice.close()
        }

    @Test fun unmuteTwiceOpensOnce() =
        runBlocking {
            val (_, voice) = conversation()
            voice.open()
            listening(voice)
            voice.setMic(false)
            eventually("closed") { mic.closes.get() == 1 }
            voice.setMic(true)
            voice.setMic(true)
            listening(voice, opens = 2)
            letAWrongActionLand()
            assertEquals(2, mic.opens.get())
            voice.close()
        }

    @Test fun twoQuietMinutesMuteAndSaySo() =
        runBlocking {
            val (_, voice) = conversation()
            mic.script(QUIET, HandsFreeEar.IDLE_MS / HandsFreeEar.BLOCK_MS)
            voice.open()
            eventually("muted") { mic.closes.get() == 1 && voice.ui.value.mutedBy == MicOff.Quiet }
            assertEquals(VoiceStage.Idle, voice.ui.value.phase)
            assertFalse(voice.ui.value.micOn)
            assertEquals(0, commits())
            voice.close()
        }

    @Test fun threeNoiseTurnsMuteAndSaySo() =
        runBlocking {
            val (chatId, voice) = conversation()
            mic.script(QUIET, 20)
            // bursts long enough to start a turn, too short to be one
            repeat(3) {
                mic.script(SPEECH, 5)
                mic.script(QUIET, 25)
            }
            voice.open()
            eventually("muted") { mic.closes.get() == 1 && voice.ui.value.mutedBy == MicOff.Noise }
            assertEquals(VoiceStage.Idle, voice.ui.value.phase)
            assertEquals(0, appends())
            assertEquals(0, commits())
            assertTrue(rows(chatId).isEmpty())
            voice.close()
        }

    @Test fun aRefusedMicrophoneMutesAndTheNextUnmuteRetries() =
        runBlocking {
            micFails = true
            val (_, voice) = conversation()
            voice.open()
            eventually("muted, saying why") { voice.ui.value.mutedBy == MicOff.Problem }
            assertEquals(Limits.microphone(), voice.limit.value)
            assertEquals(VoiceStage.Idle, voice.ui.value.phase)
            micFails = false
            voice.setMic(true)
            listening(voice)
            assertNull(voice.limit.value)
            assertTrue(voice.ui.value.micOn)
            voice.close()
        }

    @Test fun aSessionThatFailsToOpenMutesAndRetryListens() =
        runBlocking {
            loadFails = true
            val (_, voice) = conversation()
            voice.open()
            eventually("muted, saying why") { voice.ui.value.mutedBy == MicOff.Problem && voice.limit.value != null }
            assertEquals(VoiceStage.Idle, voice.ui.value.phase)
            assertEquals(0, mic.opens.get())
            loadFails = false
            voice.retry()
            listening(voice)
            assertNull(voice.limit.value)
            assertTrue(voice.ui.value.micOn)
            voice.close()
        }

    @Test fun aQuickMuteAndUnmuteWhileListeningKeepsListening() =
        runBlocking {
            val actor = Executors.newSingleThreadExecutor()
            try {
                val (_, voice) = conversation(dispatcher = actor.asCoroutineDispatcher())
                val broken = watchInvariants(voice)
                voice.open()
                listening(voice)
                // the actor is busy: both taps land before the step of the first has run
                val busy = CountDownLatch(1)
                actor.execute { busy.await(5, TimeUnit.SECONDS) }
                voice.setMic(false)
                voice.setMic(true)
                busy.countDown()
                letAWrongActionLand()
                // the stale mute was skipped, so the one microphone stayed open; the view says so, not "Starting"
                assertEquals(1, mic.opens.get())
                assertEquals(0, mic.closes.get())
                assertEquals(VoiceStage.Listening, voice.ui.value.phase)
                assertTrue(voice.ui.value.micOn)
                assertEquals(emptyList<String>(), broken)
                voice.close()
            } finally {
                actor.shutdown()
            }
        }

    @Test fun aSessionTheServerEndsMutesTheMicAndRetryOpensANewOne() =
        runBlocking {
            val (_, voice) = conversation()
            voice.open()
            listening(voice)
            // the server ends the session: its events complete
            fake.endRealtimeSessions()
            eventually("muted, saying why") { voice.ui.value.mutedBy == MicOff.Problem }
            assertEquals(VoiceStage.Idle, voice.ui.value.phase)
            assertFalse(voice.ui.value.micOn)
            assertEquals(
                "LFM3 Omni 2B stopped talking. Try again.",
                voice.limit.value
                    ?.line.englishOrNull,
            )
            voice.retry()
            listening(voice, opens = 2)
            assertNull(voice.limit.value)
            assertTrue(voice.ui.value.micOn)
            voice.close()
        }

    @Test fun anErrorEndsTheWaitAndAStopPendingForTheReplyDoesNotCancelTheNextOne() =
        runBlocking {
            quietCaptions()
            // no reply scripted for the first turn: the session answers it with an error
            val (chatId, voice) = conversation()
            val inSave = CountDownLatch(1)
            val saveGate = CompletableDeferred<Unit>()
            dao.beforeInsertMessage = {
                inSave.countDown()
                saveGate.await()
            }
            voice.open()
            scriptATurn()
            assertTrue(inSave.await(5, TimeUnit.SECONDS))
            // a stop while the turn is being sent leaves a cancel waiting for the reply that was never to come
            voice.stopReply()
            letAWrongActionLand()
            saveGate.complete(Unit)
            eventually("the line, and listening again") {
                voice.limit.value
                    ?.line
                    ?.english == "Voice couldn't answer that." &&
                    voice.ui.value.phase == VoiceStage.Listening
            }
            fake.voiceReply { text("Hi.") }
            say()
            eventually("the next turn is answered") { rows(chatId).size == 3 }
            assertTrue("response.cancel" !in sentTypes())
            assertEquals("Hi.", rows(chatId).last().text)
            voice.close()
        }

    @Test fun aLineThatIsNotAMicrophoneProblemLeavesTheMicAsItIsWhenItsButtonIsPressed() =
        runBlocking {
            val (_, voice) = conversation()
            voice.open()
            listening(voice)
            // no reply scripted: the session answers the turn with an error, a line about the answer, not the mic
            scriptATurn()
            eventually("the line, and listening again") {
                voice.limit.value
                    ?.line
                    ?.english == "Voice couldn't answer that." &&
                    voice.ui.value.phase == VoiceStage.Listening
            }
            val opens = mic.opens.get()
            val closes = mic.closes.get()
            voice.setMic(false)
            eventually("closed") { mic.closes.get() == closes + 1 }
            // Try again on an answer that failed, like closing a disk-full line, is not a request to listen
            voice.retry()
            letAWrongActionLand()
            assertFalse(voice.ui.value.micOn)
            assertEquals(opens, mic.opens.get())
            assertNull(voice.limit.value)
            voice.close()
        }

    @Test fun aMicrophoneLostToAnotherAppSaysSoWithANoteNotARetry() =
        runBlocking {
            val (_, voice) = conversation()
            voice.open()
            listening(voice)
            mic.lost = true
            eventually("muted, saying why") { voice.ui.value.mutedBy == MicOff.Problem }
            assertEquals(VoiceLimits.microphoneTaken(), voice.limit.value)
            voice.dismissLimit()
            assertNull(voice.limit.value)
            assertFalse(voice.ui.value.micOn)
            voice.close()
        }

    @Test fun leavingKeepsTheMicAndComingBackListensOnlyIfItWasOn() =
        runBlocking {
            val (chatId, voice) = conversation()
            voice.open()
            listening(voice)
            voice.pause()
            eventually("paused") { !engine.replying.value && mic.closes.get() == 1 }
            assertEquals(VoiceStage.Idle, voice.ui.value.phase)
            assertTrue(voice.ui.value.micOn)
            voice.resume()
            listening(voice, opens = 2)

            voice.setMic(false)
            eventually("muted") { mic.closes.get() == 2 }
            voice.pause()
            eventually("the model is free to go") { !engine.replying.value }
            voice.resume()
            letAWrongActionLand()
            assertEquals(2, mic.opens.get())
            assertFalse(engine.replying.value)
            assertFalse(voice.ui.value.micOn)
            assertEquals(VoiceStage.Idle, voice.ui.value.phase)
            // asking for the mic again opens the session again
            voice.setMic(true)
            listening(voice, opens = 3)
            voice.close()
            eventually("closed") { !engine.replying.value && mic.closes.get() == 3 }
            assertEquals(0, commits())
            assertTrue(rows(chatId).isEmpty())
        }

    @Test fun closingMidTurnClosesTheMicrophoneOnceAndSendsNothing() =
        runBlocking {
            val (chatId, voice) = conversation()
            mic.script(QUIET, 6)
            mic.script(SPEECH, 10)
            mic.script(QUIET, 3)
            voice.open()
            eventually("the turn is heard") { appends() == 19 }
            voice.close()
            eventually("closed") { !engine.replying.value && mic.closes.get() == 1 }
            letAWrongActionLand()
            assertEquals(1, mic.opens.get())
            assertEquals(0, commits())
            assertTrue(rows(chatId).isEmpty())
        }

    @Test fun anErrorListensAgainWithTheMicOn() =
        runBlocking {
            // no reply scripted: the session answers the turn with an error
            val (_, voice) = conversation()
            voice.open()
            say()
            eventually("the error said, and listening again") {
                voice.limit.value != null && voice.ui.value.phase == VoiceStage.Listening && mic.opens.get() == 2
            }
            voice.close()
        }

    @Test fun anErrorListensAgainWithTheMicOnAndStaysIdleWithItOff() =
        runBlocking {
            // no reply scripted: the session answers the turn with an error
            val (_, voice) = conversation()
            voice.open()
            say()
            eventually("the error said, and listening again") {
                voice.limit.value != null && voice.ui.value.phase == VoiceStage.Listening && mic.opens.get() == 2
            }
            voice.close()

            // a second conversation on the same microphone, opened after the first was closed: the first's late close
            // must not take the second's microphone
            val (_, muted) = conversation()
            dao.beforeInsertMessage = {}
            val saveGate = CompletableDeferred<Unit>()
            val inSave = CountDownLatch(1)
            dao.beforeInsertMessage = {
                inSave.countDown()
                saveGate.await()
            }
            val opensBefore = mic.opens.get()
            muted.open()
            scriptATurn()
            assertTrue(inSave.await(5, TimeUnit.SECONDS))
            muted.setMic(false)
            saveGate.complete(Unit)
            eventually("idle after the error") { muted.ui.value.phase == VoiceStage.Idle && commits() == 2 }
            assertEquals(opensBefore + 1, mic.opens.get())
            assertFalse(muted.ui.value.micOn)
            muted.close()
        }

    @Test fun anErrorWhileMutedLeavesVoiceModeIdle() =
        runBlocking {
            val (_, muted) = conversation()
            val saveGate = CompletableDeferred<Unit>()
            val inSave = CountDownLatch(1)
            dao.beforeInsertMessage = {
                inSave.countDown()
                saveGate.await()
            }
            muted.open()
            scriptATurn()
            assertTrue(inSave.await(5, TimeUnit.SECONDS))
            muted.setMic(false)
            saveGate.complete(Unit)
            eventually("idle after the error") { muted.ui.value.phase == VoiceStage.Idle && muted.limit.value != null }
            assertEquals(1, commits())
            assertEquals(1, mic.opens.get())
            assertFalse(muted.ui.value.micOn)
            muted.close()
        }

    @Test fun theViewStateKeepsItsInvariants() =
        runBlocking {
            quietCaptions()
            fake.voiceReply { audio(ShortArray(4_800)) }
            speaker.holdDrain = CompletableDeferred()
            val (_, voice) = conversation()
            val broken = watchInvariants(voice)
            voice.open()
            say()
            eventually("speaking") { voice.ui.value.phase == VoiceStage.Speaking }
            voice.setMic(false)
            voice.setMic(true)
            voice.stopReply()
            eventually("listening") { voice.ui.value.phase == VoiceStage.Listening }
            voice.setMic(false)
            eventually("idle") { voice.ui.value.phase == VoiceStage.Idle }
            voice.pause()
            voice.resume()
            voice.setMic(true)
            eventually("listening again") { voice.ui.value.phase == VoiceStage.Listening }
            letAWrongActionLand()
            assertEquals(emptyList<String>(), broken)
            assertTrue(voice.ui.value.micOn)
            voice.close()
        }
}
