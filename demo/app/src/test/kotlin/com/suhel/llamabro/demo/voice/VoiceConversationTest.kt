package com.suhel.llamabro.demo.voice

import com.suhel.llamabro.demo.data.MessageKind
import com.suhel.llamabro.demo.data.MessageState
import com.suhel.llamabro.demo.eventually
import com.suhel.llamabro.demo.letAWrongActionLand
import com.suhel.llamabro.demo.runtime.HostState
import com.suhel.llamabro.demo.runtime.Limits
import com.suhel.llamabro.demo.text.englishOrNull
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.job
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/** Voice mode (D100, D191): the session, its focus, its turns and its replies. */
class VoiceConversationTest : VoiceConversationFixture() {
    @Test fun aSpokenTurnIsSavedWithItsCaptionAndTheSpokenReply() =
        runBlocking {
            fake.transcript("Tell me a story.")
            fake.voiceReply {
                text("Once upon ")
                audio(ShortArray(2_400) { 1_000 })
                text("a time.")
                audio(ShortArray(2_400) { -1_000 })
            }
            val (chatId, voice) = conversation()
            voice.open()
            eventually("the session opened") { voice.ui.value.voice == "female" }
            say()
            eventually("the reply is saved") { rows(chatId).size == 2 }
            eventually("the caption is saved") { rows(chatId)[0].text.isNotEmpty() }
            eventually("listening again") { voice.ui.value.phase == VoiceStage.Listening }

            val (user, reply) = rows(chatId)
            assertEquals(MessageKind.User, user.kind)
            assertEquals("Tell me a story.", user.text)
            assertTrue(user.voice!!.file.length() > 44)
            assertEquals(MessageKind.Assistant, reply.kind)
            assertEquals("Once upon a time.", reply.text)
            assertEquals(MessageState.Done, reply.state)
            assertEquals(200L, reply.voice?.millis) // 4,800 samples at 24 kHz
            assertEquals(4_800, speaker.played.get())
            assertEquals("Tell me a story.", voice.ui.value.userWords)
            assertEquals("Once upon a time.", voice.ui.value.caption)

            val setup = fake.realtimeEvents.first()
            assertTrue(setup, setup.contains(""""voice":"female","language":"en""""))
            // the model card's voice-chat prompt leads, then the conversational line (D189)
            assertTrue(
                setup,
                setup.contains("\"instructions\":\"Respond with interleaved text and audio.\\nYou are a helpful voice"),
            )
            assertTrue(setup, setup.contains("Never repeat their words back."))
            assertTrue(setup, setup.contains(""""max_output_tokens":1024"""))
            assertEquals(listOf("input_audio_buffer.commit", "response.create"), sentTypes().takeLast(2))
            voice.close()
        }

    @Test fun withoutCaptionsTheModelLoadsWithOneSlotAndTheTurnHasNoText() =
        runBlocking {
            quietCaptions()
            fake.voiceReply { text("Hi.") }
            val (chatId, voice) = conversation()
            voice.open()
            say()
            eventually("the reply is saved") { rows(chatId).size == 2 }
            assertEquals("", rows(chatId)[0].text)
            assertNull(rows(chatId)[1].voice)
            assertEquals(1, (host.state.value as HostState.Ready).config.slots)
            voice.close()
        }

    @Test fun aBlipShorterThanATurnSendsNothing() =
        runBlocking {
            val (chatId, voice) = conversation()
            // 150 ms of loud blocks in a quiet room: under what starts a turn
            mic.script(QUIET, 6)
            mic.script(SPEECH, 3)
            mic.script(QUIET, 20)
            voice.open()
            eventually("all of it read") { mic.reads.get() == 29 }
            letAWrongActionLand()
            assertTrue(rows(chatId).isEmpty())
            assertEquals(0, appends())
            assertEquals(0, commits())
            assertEquals(VoiceStage.Listening, voice.ui.value.phase)
            assertFalse(voice.ui.value.hearing)
            voice.close()
        }

    @Test fun stopReplyWhileSpeakingKeepsWhatWasSaidAndListensOn() =
        runBlocking {
            fake.transcript("One.")
            fake.voiceReply { audio(ShortArray(4_800)) }
            speaker.holdDrain = CompletableDeferred()
            val (chatId, voice) = conversation()
            voice.open()
            say()
            eventually("speaking") { voice.ui.value.phase == VoiceStage.Speaking }
            voice.stopReply()
            eventually("listening") { voice.ui.value.phase == VoiceStage.Listening }
            assertTrue(speaker.stops.get() > 0)
            eventually("the reply is kept") { rows(chatId).size == 2 }
            voice.close()
        }

    @Test fun stopReplyOnAReplyThatIsStillBeingMadeCancelsItAndMarksItStopped() =
        runBlocking {
            quietCaptions()
            fake.voiceReply {
                text("Once upon a time.")
                audio(ShortArray(4_800))
                holdUntilCancelled()
            }
            speaker.holdDrain = CompletableDeferred()
            val (chatId, voice) = conversation()
            voice.open()
            say()
            eventually("speaking") { voice.ui.value.phase == VoiceStage.Speaking }
            voice.stopReply()
            eventually("listening") { voice.ui.value.phase == VoiceStage.Listening }
            eventually("the server was told") { "response.cancel" in sentTypes() }
            eventually("the reply is kept, stopped") { rows(chatId).size == 2 }
            assertEquals(MessageState.Stopped, rows(chatId)[1].state)
            assertEquals("Once upon a time.", rows(chatId)[1].text)
            voice.close()
        }

    @Test fun stopDropsTheSpeechStillQueued() =
        runBlocking {
            fake.transcript("One.")
            fake.voiceReply { repeat(5) { audio(ShortArray(4_800)) } }
            speaker.blockWrites = CountDownLatch(1)
            val (_, voice) = conversation()
            voice.open()
            say()
            eventually("speaking") { voice.ui.value.phase == VoiceStage.Speaking && speaker.played.get() > 0 }
            voice.stopReply()
            eventually("listening") { voice.ui.value.phase == VoiceStage.Listening }
            assertEquals("speech played on after Stop", 0, speaker.writesAfterStop.get())
            voice.close()
        }

    @Test fun pausingLetsTheModelGoAndComingBackOpensAgain() =
        runBlocking {
            fake.transcript("First.")
            fake.voiceReply { text("A.") }
            fake.transcript("Second.")
            fake.voiceReply { text("B.") }
            val (chatId, voice) = conversation()
            voice.open()
            say()
            eventually("the first reply") { rows(chatId).size == 2 }
            voice.pause()
            eventually("the model is free to go") { !engine.replying.value }
            voice.resume()
            say()
            eventually("the second reply") { rows(chatId).size == 4 }
            assertEquals(2, sentTypes().count { it == "session.update" })
            assertEquals(listOf("First.", "A.", "Second.", "B."), rows(chatId).map { it.text })
            voice.close()
        }

    @Test fun aSessionTheModelRefusesSaysVoiceCouldntStartAndMutes() =
        runBlocking {
            // a model that doesn't hear refuses a voice session
            fake.supportsAudio = false
            val (_, voice) = conversation()
            voice.open()
            eventually("the line") { voice.limit.value != null }
            assertEquals(
                "Voice couldn't start.",
                voice.limit.value
                    ?.line.englishOrNull,
            )
            eventually("muted") { voice.ui.value.mutedBy == MicOff.Problem }
            voice.close()
        }

    @Test fun theChosenVoiceIsUsedWhenTheModelHasIt() =
        runBlocking {
            settings.voice.setVoice("male")
            val (_, voice) = conversation()
            voice.open()
            eventually("open") { voice.ui.value.voice == "male" }
            assertTrue(fake.realtimeEvents.first().contains(""""voice":"male","language":"en""""))
            voice.close()
        }

    @Test fun aVoiceTheModelLacksFallsBackToItsFirst() =
        runBlocking {
            settings.voice.setVoice("robot")
            val (_, voice) = conversation()
            voice.open()
            eventually("open") { voice.ui.value.voice == "female" }
            voice.close()
        }

    @Test fun aRefusedMicrophoneSaysSo() =
        runBlocking {
            micFails = true
            val (_, voice) = conversation()
            voice.open()
            eventually("the line") { voice.limit.value != null }
            assertEquals(Limits.microphone(), voice.limit.value)
            eventually("muted, saying so") { voice.ui.value.mutedBy == MicOff.Problem }
            assertEquals(VoiceStage.Idle, voice.ui.value.phase)
            voice.close()
        }

    @Test fun theBlockBeingReadAtAMuteIsPartOfTheSentTurn() =
        runBlocking {
            quietCaptions()
            fake.voiceReply { text("Hi.") }
            val (chatId, voice) = conversation()
            val gate = CountDownLatch(1)
            // a room, speech and a breath, with no pause yet: the turn is confirmed and still going
            mic.script(QUIET, 6)
            mic.script(SPEECH, 10)
            mic.script(QUIET, 3)
            mic.gate = gate
            voice.open()
            // nineteen blocks heard by the ear, and the twentieth being read when the microphone is muted
            assertTrue(mic.atGate.await(5, TimeUnit.SECONDS))
            eventually("the turn is heard") { appends() == 19 }
            voice.setMic(false)
            // the mute step has run (it sent the turn) while the read is still waiting at the gate: the read returns
            // only after the reader was told to stop, and a reader cancelled there would drop the block it was reading
            eventually("the mute sent the turn") { voice.ui.value.phase == VoiceStage.Thinking }
            gate.countDown()
            eventually("the turn is saved") { rows(chatId).isNotEmpty() }
            val clip = rows(chatId)[0].voice!!
            assertEquals(20, mic.reads.get())
            assertEquals(1_000L, clip.millis) // 20 blocks of 50 ms
            assertEquals(44L + 20 * 800 * 2, clip.file.length())
            assertEquals(20, appends())
            voice.close()
        }

    @Test fun theSessionHoldsOneFocusFromItsOpeningToItsEnd() =
        runBlocking {
            val focus = CountingFocus()
            val (_, voice) = conversation(focus)
            voice.open()
            eventually("open") { voice.ui.value.voice != null }
            assertEquals(1, focus.takes.get())
            voice.pause()
            eventually("released") { focus.releases.get() == 1 }
            voice.pause()
            voice.open()
            eventually("taken again") { focus.takes.get() == 2 }
            voice.close()
            eventually("released again") { focus.releases.get() == 2 }
            letAWrongActionLand()
            assertEquals(2, focus.releases.get())
        }

    @Test fun stoppingAReplyTheServerHasFinishedSendsNoCancel() =
        runBlocking {
            quietCaptions()
            fake.voiceReply { audio(ShortArray(4_800)) }
            speaker.holdDrain = CompletableDeferred()
            val (chatId, voice) = conversation()
            voice.open()
            say()
            eventually("saved while it still plays") {
                rows(chatId).size == 2 && voice.ui.value.phase == VoiceStage.Speaking
            }
            voice.stopReply()
            eventually("listening") { voice.ui.value.phase == VoiceStage.Listening }
            assertTrue("response.cancel" !in sentTypes())
            assertTrue(speaker.stops.get() > 0)
            voice.close()
        }

    // a regression guard: the language used to follow the phone's locale, and an English instruction with another
    // spoken language read the question back (D189)
    @Test fun voiceModeSpeaksEnglish() =
        runBlocking {
            val (_, voice) = conversation()
            voice.open()
            eventually("open") { voice.ui.value.voice != null }
            assertTrue(fake.realtimeEvents.first().contains(""""language":"en""""))
            assertEquals("en", VoiceConversation.SPOKEN_LANGUAGE)
            voice.close()
        }

    @Test fun theSessionAlwaysAsksForCallRouting() =
        runBlocking {
            val focus = CountingFocus()
            val (_, voice) = conversation(focus)
            voice.open()
            eventually("open") { voice.ui.value.voice != null }
            assertEquals(true, focus.asked)
            voice.close()
        }

    @Test fun customInstructionsFollowTheBuiltInOnesAfterABlankLine() =
        runBlocking {
            settings.setInstructions("I am a pilot.", "")
            val (_, voice) = conversation()
            voice.open()
            eventually("open") { voice.ui.value.voice != null }
            val setup = fake.realtimeEvents.first()
            assertTrue(setup, setup.contains("Never repeat their words back.\\n\\nAbout me: I am a pilot."))
            voice.close()
        }

    @Test fun theSessionEndsAndTheModelIsLetGoWhenTheScopeIsCancelledWhileLeavingTheScreen() =
        runBlocking {
            quietCaptions()
            val focus = CountingFocus()
            // the actor on one thread of our own: a task queued there after a step runs once the step has suspended
            val actor = Executors.newSingleThreadExecutor()
            try {
                val (_, voice) = conversation(focus, actor.asCoroutineDispatcher())
                voice.open()
                eventually("listening") { voice.ui.value.phase == VoiceStage.Listening }
                // a read under way, as a phone's microphone is mid-block when the screen goes
                val gate = CountDownLatch(1)
                mic.gate = gate
                assertTrue(mic.atGate.await(5, TimeUnit.SECONDS))
                // the activity stops: the pause's step starts ending the session and waits for the read to finish
                voice.pause()
                withContext(actor.asCoroutineDispatcher()) {}
                assertEquals("the session ended before the read did", 0, focus.releases.get())
                // the view model is cleared, then the app's container cancels its scope (the journeys' teardown,
                // AppContainer.close): the pause's step is cancelled at that wait, and the close's never runs
                voice.close()
                scope.cancel()
                gate.countDown()
                scope.coroutineContext.job.join()
                assertEquals("the session's focus is still held", 1, focus.releases.get())
                assertTrue("the model is still held", withTimeoutOrNull(2_000) { host.release() } == true)
            } finally {
                actor.shutdown()
            }
        }

    @Test fun aReplyThatCantBeSavedAsTheSessionEndsStillLetsTheModelGo() =
        runBlocking {
            quietCaptions()
            fake.voiceReply {
                text("Once upon a time.")
                holdUntilCancelled()
            }
            val (chatId, voice) = conversation()
            voice.open()
            eventually("listening") { voice.ui.value.phase == VoiceStage.Listening }
            say()
            eventually("the reply is being made") { voice.ui.value.caption != "" }
            // the stopped reply is saved as the session ends, and the store refuses it
            dao.beforeInsertMessage = { throw IllegalStateException("database or disk is full") }
            voice.close()
            assertTrue("the model is still held", withTimeoutOrNull(2_000) { host.release() } == true)
            // the session has ended: voice mode says so, and only the person's turn is in the chat
            eventually("ended") { voice.ui.value.phase == VoiceStage.Idle }
            assertEquals(listOf(MessageKind.User), rows(chatId).map { it.kind })
        }

    @Test fun aSessionTheServerEndsWhileItsReplyCantBeSavedStillMutesAndSaysWhy() =
        runBlocking {
            quietCaptions()
            fake.voiceReply {
                text("Once upon a time.")
                holdUntilCancelled()
            }
            val (_, voice) = conversation()
            voice.open()
            eventually("listening") { voice.ui.value.phase == VoiceStage.Listening }
            say()
            eventually("the reply is being made") { voice.ui.value.caption != "" }
            dao.beforeInsertMessage = { throw IllegalStateException("database or disk is full") }
            // the server ends the session, and saving the reply it cut short fails
            fake.endRealtimeSessions()
            // the microphone doesn't say On over nothing: it mutes, the line says why, and the model is let go
            eventually("muted, saying why") { voice.ui.value.mutedBy == MicOff.Problem }
            assertEquals(VoiceStage.Idle, voice.ui.value.phase)
            assertEquals(
                "LFM3 Omni 2B stopped talking. Try again.",
                voice.limit.value
                    ?.line.englishOrNull,
            )
            assertTrue("the model is still held", withTimeoutOrNull(2_000) { host.release() } == true)
            voice.close()
        }

    @Test fun theModelIsLetGoWhenTheScopeEndsBeforeAnyStepEndsTheSession() =
        runBlocking {
            quietCaptions()
            val (_, voice) = conversation()
            voice.open()
            eventually("listening") { voice.ui.value.phase == VoiceStage.Listening }
            // the scope ends with the session open: the close asked after it is a step that never runs
            scope.cancel()
            voice.close()
            scope.coroutineContext.job.join()
            assertTrue("the model is still held", withTimeoutOrNull(2_000) { host.release() } == true)
        }
}
