package com.suhel.llamabro.demo.voice

import com.suhel.llamabro.demo.eventually
import com.suhel.llamabro.demo.letAWrongActionLand
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/** Voice mode's microphone under a reply (D191): talking over it, the echo, muting and the llama's stop (D147). */
class MicVoiceRepliesTest : MicVoiceFixture() {
    @Test fun mutingWhileSpeakingClosesTheEarAndTheReplyPlaysOn() =
        runBlocking {
            quietCaptions()
            fake.voiceReply { audio(ShortArray(4_800)) }
            speaker.holdDrain = CompletableDeferred()
            val (chatId, voice) = conversation()
            val broken = watchInvariants(voice)
            voice.open()
            say()
            eventually(
                "the ear under the reply",
            ) { voice.ui.value.phase == VoiceStage.Speaking && mic.opens.get() == 2 }
            voice.setMic(false)
            eventually("the ear closed") { mic.closes.get() == 2 }
            letAWrongActionLand()
            assertEquals(VoiceStage.Speaking, voice.ui.value.phase)
            assertTrue("response.cancel" !in sentTypes())
            assertEquals(0, speaker.stops.get())
            speaker.holdDrain?.complete(Unit)
            eventually("idle") { voice.ui.value.phase == VoiceStage.Idle && rows(chatId).size == 2 }
            assertEquals(2, mic.opens.get())
            assertEquals(emptyList<String>(), broken)
            voice.close()
        }

    @Test fun unmutingWhileSpeakingArmsInterruption() =
        runBlocking {
            quietCaptions()
            fake.voiceReply { audio(ShortArray(4_800)) }
            fake.voiceReply { text("Sure.") }
            speaker.holdDrain = CompletableDeferred()
            val (chatId, voice) = conversation()
            val broken = watchInvariants(voice)
            voice.open()
            say()
            eventually(
                "the ear under the reply",
            ) { voice.ui.value.phase == VoiceStage.Speaking && mic.opens.get() == 2 }
            voice.setMic(false)
            eventually("the ear closed") { mic.closes.get() == 2 }
            voice.setMic(true)
            eventually("the ear again") { mic.opens.get() == 3 }
            assertEquals(VoiceStage.Speaking, voice.ui.value.phase)
            // the echo guard's warm-up, then speech well over the room, then a pause
            mic.script(QUIET, 12)
            mic.script(OVER_NOISE, 10)
            mic.script(QUIET, 20)
            eventually("the second turn is answered") { rows(chatId).size == 4 }
            assertTrue(speaker.stops.get() > 0)
            assertEquals(2, commits())
            assertEquals(emptyList<String>(), broken)
            voice.close()
        }

    @Test fun talkingOverAReplyInterruptsItWhileTheMicIsOn() =
        runBlocking {
            quietCaptions()
            fake.voiceReply { audio(ShortArray(4_800)) }
            fake.voiceReply { text("Sure.") }
            speaker.holdDrain = CompletableDeferred()
            val (chatId, voice) = conversation()
            voice.open()
            say()
            eventually("speaking") { voice.ui.value.phase == VoiceStage.Speaking }
            // the echo cancellation's warm-up, then speech well over the room, then a pause
            mic.script(QUIET, 12)
            mic.script(OVER_NOISE, 10)
            mic.script(QUIET, 20)
            eventually("the second turn is answered") { rows(chatId).size == 4 }
            // the fake sends a reply whole, so it was only playing out: stopped here, with nothing for the server to cancel
            assertTrue("response.cancel" !in sentTypes())
            assertTrue(speaker.stops.get() > 0)
            assertEquals(2, commits())
            assertEquals(listOf("", "", "", "Sure."), rows(chatId).map { it.text })
            voice.close()
        }

    @Test fun echoAloneNeverInterrupts() =
        runBlocking {
            quietCaptions()
            fake.voiceReply { audio(ShortArray(4_800)) }
            speaker.holdDrain = CompletableDeferred()
            speaker.level = LOUD_PLAYBACK
            val (chatId, voice) = conversation()
            voice.open()
            say()
            eventually(
                "the ear under the reply",
            ) { voice.ui.value.phase == VoiceStage.Speaking && mic.opens.get() == 2 }
            // the room, then the reply's echo 10 dB under what plays, for the whole of it
            mic.script(QUIET, 2)
            mic.script(ECHO, 60)
            eventually("the echo read") { mic.reads.get() == 36 + 62 }
            letAWrongActionLand()
            assertEquals(0, speaker.stops.get())
            assertEquals(VoiceStage.Speaking, voice.ui.value.phase)
            speaker.holdDrain?.complete(Unit)
            eventually("the reply played out") { voice.ui.value.phase == VoiceStage.Listening }
            assertTrue("response.cancel" !in sentTypes())
            assertEquals(0, speaker.stops.get())
            assertEquals(2, rows(chatId).size)
            voice.close()
        }

    @Test fun stopReplyWhileThinkingCancelsTheReplyAsItStarts() =
        runBlocking {
            quietCaptions()
            fake.voiceReply {
                text("Hi.")
                audio(ShortArray(4_800))
            }
            // the turn's saving is held open: voice mode is waiting for the reply, which has not been asked for yet
            val inSave = CountDownLatch(1)
            val saveGate = CompletableDeferred<Unit>()
            dao.beforeInsertMessage = {
                inSave.countDown()
                saveGate.await()
            }
            val (chatId, voice) = conversation()
            voice.open()
            scriptATurn()
            assertTrue(inSave.await(5, TimeUnit.SECONDS))
            voice.stopReply()
            letAWrongActionLand()
            saveGate.complete(Unit)
            eventually("the reply is cancelled as it starts") { "response.cancel" in sentTypes() }
            eventually("listening") { voice.ui.value.phase == VoiceStage.Listening }
            letAWrongActionLand()
            assertEquals(0, speaker.played.get())
            // the person's turn is kept, and no reply row
            assertEquals(1, rows(chatId).size)
            voice.close()
        }

    @Test fun stopReplyWithTheMicOffGoesIdle() =
        runBlocking {
            quietCaptions()
            fake.voiceReply { audio(ShortArray(4_800)) }
            speaker.holdDrain = CompletableDeferred()
            val (_, voice) = conversation()
            voice.open()
            say()
            eventually(
                "the ear under the reply",
            ) { voice.ui.value.phase == VoiceStage.Speaking && mic.opens.get() == 2 }
            voice.setMic(false)
            eventually("the ear closed") { mic.closes.get() == 2 }
            voice.stopReply()
            eventually("idle") { voice.ui.value.phase == VoiceStage.Idle }
            assertTrue(speaker.stops.get() > 0)
            assertEquals(2, mic.opens.get())
            voice.close()
        }

    @Test fun aStopAfterTheReplyEndedDoesNothing() =
        runBlocking {
            quietCaptions()
            fake.voiceReply { text("Hi.") }
            val (chatId, voice) = conversation()
            voice.open()
            say()
            eventually("answered, and listening again") {
                rows(chatId).size == 2 && mic.opens.get() == 2 && voice.ui.value.phase == VoiceStage.Listening
            }
            val closes = mic.closes.get()
            voice.stopReply()
            letAWrongActionLand()
            assertTrue("response.cancel" !in sentTypes())
            assertEquals(closes, mic.closes.get())
            assertEquals(VoiceStage.Listening, voice.ui.value.phase)
            voice.close()
        }

    @Test fun theEarUnderAReplyListensOnOnTheSameMicrophone() =
        runBlocking {
            quietCaptions()
            // three pieces: the reply goes on playing after the ear opens under it
            fake.voiceReply { repeat(3) { audio(ShortArray(4_800)) } }
            speaker.holdDrain = CompletableDeferred()
            val (_, voice) = conversation()
            voice.open()
            say()
            eventually(
                "the ear under the reply",
            ) { voice.ui.value.phase == VoiceStage.Speaking && mic.opens.get() == 2 }
            assertTrue(speaker.draining.await(5, TimeUnit.SECONDS))
            speaker.holdDrain?.complete(Unit)
            eventually("listening on") { voice.ui.value.phase == VoiceStage.Listening && !voice.ui.value.hearing }
            assertEquals(2, mic.opens.get())
            assertEquals(1, mic.closes.get())
            voice.close()
        }

    @Test fun stoppingAReplyMidWriteDoesNotCutTheTurnThatInterruptedIt() =
        runBlocking {
            quietCaptions()
            fake.voiceReply { repeat(5) { audio(ShortArray(4_800)) } }
            fake.voiceReply { text("Sure.") }
            speaker.blockWrites = CountDownLatch(1)
            val (chatId, voice) = conversation()
            voice.open()
            say()
            eventually(
                "the ear under the reply",
            ) { voice.ui.value.phase == VoiceStage.Speaking && mic.opens.get() == 2 }
            mic.script(QUIET, 12)
            mic.script(OVER_NOISE, 10)
            mic.script(QUIET, 20)
            eventually("interrupted") { speaker.stops.get() > 0 }
            eventually("the second turn is answered") { rows(chatId).size == 4 }
            // the speech that interrupted and its onset, and the pause that ended it, all on the ear that listened
            // under the reply (a clip that began at the interruption on a new microphone would lack its onset)
            val clip = rows(chatId)[2].voice!!
            assertTrue("${clip.millis}", clip.millis >= (10 + 18) * BLOCK)
            assertEquals("commits", 2, commits())
            voice.close()
        }

    @Test fun echoReadWhileTheReplyPlayedIsStillEchoWhenTheActorHearsItInAPause() =
        runBlocking {
            quietCaptions()
            fake.voiceReply { audio(ShortArray(4_800)) }
            speaker.holdDrain = CompletableDeferred()
            speaker.level = LOUD_PLAYBACK
            val actor = Executors.newSingleThreadExecutor()
            try {
                val (_, voice) = conversation(dispatcher = actor.asCoroutineDispatcher())
                voice.open()
                say()
                eventually("the ear under the reply") {
                    voice.ui.value.phase == VoiceStage.Speaking &&
                        mic.opens.get() == 2
                }
                // the warm-up: the room, then the reply's echo 10 dB under what plays
                mic.script(QUIET, 2)
                mic.script(ECHO, 12)
                eventually("the warm-up read") { mic.reads.get() == 36 + 14 }
                letAWrongActionLand()
                // the actor busy while more echo is read under the loud reply, and heard only once the reply pauses
                val busy = CountDownLatch(1)
                actor.execute { busy.await(5, TimeUnit.SECONDS) }
                mic.script(ECHO, 30)
                eventually("the echo read") { mic.reads.get() == 36 + 44 }
                speaker.level = 0f
                busy.countDown()
                letAWrongActionLand()
                assertEquals(0, speaker.stops.get())
                assertEquals(VoiceStage.Speaking, voice.ui.value.phase)
                voice.close()
            } finally {
                actor.shutdown()
            }
        }

    @Test fun anErrorBetweenATurnAndItsReplyLeavesTheEarUnderTheReplyWithTheEchoGuard() =
        runBlocking {
            quietCaptions()
            // an error ends the wait and opens an ear before the reply, which then starts (whatever upstream's errors are)
            fake.voiceErrorBeforeNextReply("server_error", "a hiccup")
            fake.voiceReply { audio(ShortArray(4_800)) }
            speaker.holdDrain = CompletableDeferred()
            speaker.level = LOUD_PLAYBACK
            val (_, voice) = conversation()
            voice.open()
            say()
            eventually("speaking") { voice.ui.value.phase == VoiceStage.Speaking }
            // the reply's echo, 10 dB under what plays, for the whole of it: with the guard it is never a turn
            mic.script(QUIET, 2)
            mic.script(ECHO, 60)
            eventually("the echo read") { mic.reads.get() == 36 + 62 }
            letAWrongActionLand()
            assertEquals(1, commits())
            assertEquals(0, speaker.stops.get())
            assertEquals(VoiceStage.Speaking, voice.ui.value.phase)
            speaker.holdDrain?.complete(Unit)
            eventually("listening after the reply") { voice.ui.value.phase == VoiceStage.Listening }
            voice.close()
        }

    @Test fun aReplyThatStartsWhileThePersonIsTalkingIsStoppedAndTheirTurnGoesOn() =
        runBlocking {
            quietCaptions()
            // an error ends the wait and opens an ear; the reply, held, starts only when the test lets it
            fake.voiceErrorBeforeNextReply("server_error", "a hiccup")
            fake.voiceReply {
                text("First.")
                audio(ShortArray(4_800))
                startsOnRelease()
            }
            fake.voiceReply { text("Sure.") }
            val (chatId, voice) = conversation()
            voice.open()
            say()
            eventually("an ear is open") { voice.ui.value.phase == VoiceStage.Listening && mic.opens.get() == 2 }
            // the person starts a turn: speech, and a breath, and no pause yet
            mic.script(QUIET, 6)
            mic.script(SPEECH, 10)
            mic.script(QUIET, 3)
            eventually("a turn has started") { voice.ui.value.hearing }
            fake.releaseVoiceReply()
            eventually("the reply that started is stopped") { "response.cancel" in sentTypes() }
            assertEquals(0, speaker.played.get())
            assertTrue(voice.ui.value.hearing)
            // their turn goes on, ends at its pause and is answered
            mic.script(QUIET, 20)
            eventually("their turn is answered") { rows(chatId).size == 3 }
            assertEquals(2, commits())
            assertEquals("Sure.", rows(chatId).last().text)
            voice.close()
        }

    @Test fun aSoundShorterThanASpokenTurnBeforeTheReplyDoesNotStopIt() =
        runBlocking {
            quietCaptions()
            fake.voiceErrorBeforeNextReply("server_error", "a hiccup")
            fake.voiceReply {
                audio(ShortArray(4_800))
                startsOnRelease()
            }
            speaker.holdDrain = CompletableDeferred()
            val (_, voice) = conversation()
            val broken = watchInvariants(voice)
            voice.open()
            say()
            eventually("an ear is open") { voice.ui.value.phase == VoiceStage.Listening && mic.opens.get() == 2 }
            // a cough: sound enough to start a turn (250 ms), and short of the 300 ms that makes it the person's
            mic.script(QUIET, 6)
            mic.script(SPEECH, 5)
            val burstGate = CountDownLatch(1)
            mic.gate = burstGate
            eventually("a turn has started") { voice.ui.value.hearing }
            fake.releaseVoiceReply()
            eventually("the reply plays") { speaker.played.get() > 0 }
            assertTrue("response.cancel" !in sentTypes())
            assertEquals(VoiceStage.Speaking, voice.ui.value.phase)
            assertEquals(emptyList<String>(), broken)
            burstGate.countDown()
            speaker.holdDrain?.complete(Unit)
            voice.close()
        }

    @Test fun speechThatGoesOnAfterASoundBeforeTheReplyInterruptsItAsAFreshTurn() =
        runBlocking {
            quietCaptions()
            fake.voiceErrorBeforeNextReply("server_error", "a hiccup")
            fake.voiceReply {
                audio(ShortArray(4_800))
                startsOnRelease()
            }
            fake.voiceReply { text("Sure.") }
            speaker.holdDrain = CompletableDeferred()
            val (chatId, voice) = conversation()
            val broken = watchInvariants(voice)
            voice.open()
            say()
            eventually("an ear is open") { voice.ui.value.phase == VoiceStage.Listening && mic.opens.get() == 2 }
            // a cough, short of a turn, and then the reply starts
            mic.script(QUIET, 6)
            mic.script(SPEECH, 5)
            val burstGate = CountDownLatch(1)
            mic.gate = burstGate
            eventually("a turn has started") { voice.ui.value.hearing }
            fake.releaseVoiceReply()
            eventually("the reply plays") { speaker.played.get() > 0 }
            val heardWhileItPlayed = appends()
            val heardWhenStopped =
                java.util.concurrent.atomic
                    .AtomicInteger(-1)
            speaker.onStop = { heardWhenStopped.compareAndSet(-1, appends()) }
            // the person goes on, well over the echo: the echo guard's warm-up, speech, then the pause
            mic.script(QUIET, 12)
            mic.script(OVER_NOISE, 10)
            // held there, so that what is checked next is checked before the pause ends their turn
            val pause = CountDownLatch(1)
            mic.gate = pause
            burstGate.countDown()
            eventually("the reply is interrupted") { speaker.stops.get() > 0 }
            // the turn that interrupted it is a fresh one: nothing was sent while the reply played
            assertEquals(1, commits())
            mic.script(QUIET, 20)
            pause.countDown()
            eventually("their turn is answered") { rows(chatId).lastOrNull()?.text == "Sure." }
            assertEquals(2, commits())
            // no audio went to the session while the reply played, until the speech that stopped it
            assertEquals(heardWhileItPlayed, heardWhenStopped.get())
            // and the burst's sound (SPEECH) is not in the turn that interrupted: only the speech over it (OVER_NOISE)
            val clip = rows(chatId).filter { it.voice != null }.last().voice!!
            val bytes = clip.file.readBytes()
            val pcm =
                java.nio.ByteBuffer
                    .wrap(
                        bytes,
                        WAV_HEADER,
                        bytes.size - WAV_HEADER,
                    ).order(java.nio.ByteOrder.LITTLE_ENDIAN)
            val samples = ShortArray((bytes.size - WAV_HEADER) / 2) { pcm.getShort(WAV_HEADER + 2 * it) }
            assertTrue("the speech over the reply is in it", samples.any { it == OVER_NOISE })
            assertTrue("the burst is not", samples.none { it == SPEECH })
            assertEquals(emptyList<String>(), broken)
            speaker.holdDrain?.complete(Unit)
            voice.close()
        }

    @Test fun onlyTheEchoAfterASoundBeforeTheReplyStartsNoTurnAndTheReplyPlaysOut() =
        runBlocking {
            quietCaptions()
            fake.voiceErrorBeforeNextReply("server_error", "a hiccup")
            fake.voiceReply {
                audio(ShortArray(4_800))
                startsOnRelease()
            }
            speaker.holdDrain = CompletableDeferred()
            speaker.level = LOUD_PLAYBACK
            val (_, voice) = conversation()
            val broken = watchInvariants(voice)
            voice.open()
            say()
            eventually("an ear is open") { voice.ui.value.phase == VoiceStage.Listening && mic.opens.get() == 2 }
            mic.script(QUIET, 6)
            mic.script(SPEECH, 5)
            val burstGate = CountDownLatch(1)
            mic.gate = burstGate
            eventually("a turn has started") { voice.ui.value.hearing }
            fake.releaseVoiceReply()
            eventually("the reply plays") { speaker.played.get() > 0 }
            // the reply's echo, 10 dB under what plays, for the whole of it
            mic.script(QUIET, 2)
            mic.script(ECHO, 60)
            burstGate.countDown()
            eventually("the echo read") { mic.reads.get() >= 36 + 12 + 62 }
            letAWrongActionLand()
            assertEquals(1, commits())
            assertEquals(0, speaker.stops.get())
            assertEquals(VoiceStage.Speaking, voice.ui.value.phase)
            assertEquals(emptyList<String>(), broken)
            speaker.holdDrain?.complete(Unit)
            eventually("listening after the reply") { voice.ui.value.phase == VoiceStage.Listening }
            voice.close()
        }

    @Test fun aSoundBeforeEachOfThreeRepliesDoesNotMuteTheMicrophoneAsNoise() =
        runBlocking {
            quietCaptions()
            repeat(HandsFreeEar.MAX_DISCARDS) {
                fake.voiceErrorBeforeNextReply("server_error", "a hiccup")
                fake.voiceReply {
                    audio(ShortArray(4_800))
                    startsOnRelease()
                }
            }
            val (_, voice) = conversation()
            val broken = watchInvariants(voice)
            voice.open()
            repeat(HandsFreeEar.MAX_DISCARDS) { round ->
                say()
                eventually("an ear is open") { voice.ui.value.phase == VoiceStage.Listening && !voice.ui.value.hearing }
                mic.script(QUIET, 6)
                mic.script(SPEECH, 5)
                val burstGate = CountDownLatch(1)
                mic.gate = burstGate
                eventually("a turn has started") { voice.ui.value.hearing }
                val played = speaker.played.get()
                fake.releaseVoiceReply()
                eventually("reply ${round + 1} plays") { speaker.played.get() > played }
                burstGate.countDown()
                eventually("it listens again") { voice.ui.value.phase == VoiceStage.Listening }
            }
            assertNull(voice.ui.value.mutedBy)
            assertTrue(voice.ui.value.micOn)
            assertEquals(emptyList<String>(), broken)
            voice.close()
        }

    private companion object {
        /** The bytes before a WAV clip's samples. */
        const val WAV_HEADER = 44
    }
}
