package com.suhel.llamabro.demo.ui.chat

import com.suhel.llamabro.demo.audio.VoiceRecorder
import com.suhel.llamabro.demo.chat.VoiceChat
import com.suhel.llamabro.demo.eventually
import com.suhel.llamabro.demo.letAWrongActionLand
import com.suhel.llamabro.demo.models.Catalog
import com.suhel.llamabro.demo.runtime.LimitAction
import com.suhel.llamabro.demo.voice.DictationRoute
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The bar's audio: the mic, voice messages, dictation (D140) and voice mode (D100). */
class ChatViewModelVoiceTest : ChatViewModelFixture() {
    @Test fun theMicShowsOnlyForAModelThatHears() =
        runBlocking {
            rememberHearing(swift)
            val hearing = viewModel(recorder = microphone(1))
            eventually("the mic") { hearing.composerNow().showsMic }
            val deaf = viewModel(model = plain, recorder = microphone(1))
            eventually("the model is known") {
                deaf.hears.value == false &&
                    deaf.handle.name.value
                        .isNotEmpty()
            }
            assertFalse(deaf.composerNow().canRecord)
        }

    @Test fun voiceModeShowsForAModelThatTalksAndOpensInANewChat() =
        runBlocking {
            val omni = Catalog.suggested.first { it.talks }.key
            settings.setVoices(omni.toString(), listOf("female"))
            val started = mutableListOf<VoiceChat>()
            val talking = viewModel(model = omni, voiceMode = voiceModeFor(started))
            eventually("the voice-mode button") { talking.composerNow().showsTalk }
            talking.voiceMode.open()
            eventually("voice mode opens") { talking.voiceMode.open.value != null }
            assertFalse(
                "a new chat has no earlier messages",
                talking.voiceMode.open.value!!
                    .startsFresh,
            )
            val chat = started.single()
            assertEquals(omni, chat.key)
            talking.voiceMode.close()
            assertNull(talking.voiceMode.open.value)
            assertEquals("nothing was said, so there is no chat", 0L, talking.handle.chatId.value)
            assertTrue(chats.chats().first().isEmpty())

            val quiet = viewModel(voiceMode = voiceModeFor(started))
            eventually("the model is known") {
                quiet.handle.name.value
                    .isNotEmpty()
            }
            assertFalse(quiet.composerNow().canTalk)
        }

    @Test fun dictationWritesTheWordsAfterWhatWasTypedAndTheHintStays() =
        runBlocking {
            fake.supportsAudio = true
            fake.streamsAudio = true
            fake.transcription("call the bank tomorrow.")
            rememberHearing(swift)
            val vm = viewModel(recorder = microphone(1), dictating = 10)
            eventually("the mic and its hint") { vm.composerNow().showsMic && vm.composerNow().micHint }
            vm.onText("Remind me to")
            vm.dictation!!.start()
            eventually("listening") { vm.composerNow().dictation != null }
            // the mic leaves while dictating: neither a voice message nor voice mode can start
            assertFalse(vm.composerNow().showsMic)
            eventually("the voice was heard") {
                vm.dictation!!
                    .now
                    ?.dictation
                    ?.let { it.millis >= 500L + QUIET_BLOCKS * 50 } == true
            }
            // the words are scripted for the live session: finished while it still opens, the dictation drops it and
            // transcribes the whole clip instead (D140), which this fake has no transcript for
            eventually("the live session") {
                vm.dictation!!
                    .now
                    ?.dictation
                    ?.route == DictationRoute.Live
            }
            vm.dictation!!.finish()
            eventually("the words in the draft") { vm.composer.value.text == "Remind me to call the bank tomorrow." }
            eventually("the bar is back") { vm.composerNow().dictation == null }
            // it teaches the hold, which dictating doesn't
            assertTrue(vm.composerNow().micHint)
        }

    @Test fun discardingADictationLeavesTheDraftAsItWas() =
        runBlocking {
            fake.supportsAudio = true
            fake.streamsAudio = true
            rememberHearing(swift)
            val vm = viewModel(recorder = microphone(1), dictating = 400)
            eventually("the mic") { vm.composerNow().canRecord }
            vm.onText("Hello")
            vm.dictation!!.start()
            eventually("listening") {
                vm
                    .composerNow()
                    .dictation
                    ?.preparing == false
            }
            vm.dictation!!.discard()
            eventually("the bar is back") { vm.composerNow().dictation == null }
            assertEquals("Hello", vm.composer.value.text)
        }

    @Test fun aRecordingIsSentAsAVoiceMessageAndLeavesTheBar() =
        runBlocking {
            fake.supportsAudio = true
            rememberHearing(swift)
            reply("I hear you")
            val vm = viewModel(recorder = microphone(10))
            eventually("the mic") { vm.composerNow().showsMic }
            val voice = vm.voice!!
            voice.start()
            // the recorder's take is the bar's source: the bar's own state is drawn from it each frame
            eventually("the recording stopped and waits") { voice.take.value?.live == false }
            assertEquals("0:01", ChatViewModel.recordingState(TakeShown(voice.take.value!!)).elapsed)
            voice.send()
            eventually("the voice message") { vm.rows.value.any { it is UserItem && it.voice != null } }
            eventually("the take is let go") { voice.take.value == null }
            val sent = (vm.rows.value.first { it is UserItem } as UserItem).voice!!
            assertEquals("0:01", sent.length)
            assertTrue(sent.file.exists())
            eventually("the reply") { vm.rows.value.any { it is ReplyItem && it.text == "I hear you" } }
        }

    @Test fun aReleasedHoldWithSpeechIsSentAndTheHintGoes() =
        runBlocking {
            fake.supportsAudio = true
            rememberHearing(swift)
            reply("I hear you")
            val vm = viewModel(recorder = microphone(10, quiet = 4))
            eventually("the mic and its hint") { vm.composerNow().showsMic && vm.composerNow().micHint }
            val voice = vm.voice!!
            assertTrue(voice.start())
            eventually("all of it heard") { voice.take.value?.millis == 700L }
            voice.release()
            eventually("the voice message") { vm.rows.value.any { it is UserItem && it.voice != null } }
            eventually("the take is let go") { voice.take.value == null }
            eventually("the hint is gone") { !vm.composerNow().micHint }
            assertNull(vm.problem.shown.value)
        }

    @Test fun aReleasedHoldWithNoSpeechSendsNothingAndSaysSoUntilTheMicIsUsedAgain() =
        runBlocking {
            rememberHearing(swift)
            val vm = viewModel(recorder = microphone(10))
            eventually("the mic") { vm.composerNow().showsMic }
            val voice = vm.voice!!
            voice.start()
            voice.release()
            eventually("the line") {
                vm.problem.shown.value
                    ?.line == "Nothing was heard, so nothing was sent."
            }
            assertNull(voice.take.value)
            assertTrue(vm.rows.value.isEmpty())
            assertTrue(
                audio
                    .file("x")
                    .parentFile!!
                    .listFiles()
                    .orEmpty()
                    .isEmpty(),
            )
            eventually("the mic is back") { vm.composerNow().showsMic }
            assertTrue(voice.start())
            assertNull("the line is about the last hold", vm.problem.shown.value)
            assertTrue(
                "a hold by accident teaches nothing",
                settings.settings
                    .first()
                    .voice
                    .let { !it.seenMicHint },
            )
        }

    @Test fun sendingALockedRecordingDoesNotAskForSpeech() =
        runBlocking {
            fake.supportsAudio = true
            rememberHearing(swift)
            reply("I hear you")
            val vm = viewModel(recorder = microphone(10))
            eventually("the mic") { vm.composerNow().showsMic }
            val voice = vm.voice!!
            voice.start()
            eventually("all of it heard") { voice.take.value?.millis == 500L }
            voice.send()
            eventually("the voice message") { vm.rows.value.any { it is UserItem && it.voice != null } }
        }

    @Test fun aHoldTheSystemTookWaitsInTheBar() =
        runBlocking {
            rememberHearing(swift)
            // paced, so that only the pause can end it
            val vm = viewModel(recorder = VoiceRecorder(audio, steadyVoice(10), scope))
            eventually("the mic") { vm.composerNow().showsMic }
            val voice = vm.voice!!
            voice.start()
            eventually("something heard") { voice.take.value?.spoken == true }
            assertTrue(voice.take.value!!.live)
            voice.pause()
            eventually("the recording waits") {
                vm
                    .composerNow()
                    .recording
                    ?.live == false
            }
            assertEquals(
                false,
                vm
                    .composerNow()
                    .recording
                    ?.settling,
            )
            assertTrue(voice.take.value!!.millis < VoiceRecorder.LIMIT_MILLIS)
            assertTrue(vm.rows.value.isEmpty())
        }

    @Test fun whatWasReleasedCantBeDiscardedUnderItsSend() =
        runBlocking {
            fake.supportsAudio = true
            rememberHearing(swift)
            reply("I hear you")
            val vm = viewModel(recorder = microphone(10, quiet = 4))
            eventually("the mic") { vm.composerNow().showsMic }
            val voice = vm.voice!!
            voice.start()
            eventually("all of it heard") { voice.take.value?.millis == 700L }
            // together, as a lift and a tap on ✕ in the same moment
            voice.release()
            assertFalse("the bar would say it threw away what is being sent", voice.discard())
            eventually("the voice message") { vm.rows.value.any { it is UserItem && it.voice != null } }
            eventually("the take is let go") { voice.take.value == null }
            letAWrongActionLand()
            assertTrue((vm.rows.value.first { it is UserItem } as UserItem).voice!!.file.exists())
        }

    @Test fun aRecordingAtItsLimitUnderTheFingerKeepsItsWarningAndIsSentOnRelease() =
        runBlocking {
            fake.supportsAudio = true
            rememberHearing(swift)
            reply("I hear you")
            // unpaced: it reaches the two minutes at once
            val vm = viewModel(recorder = microphone(100_000, quiet = 4))
            eventually("the mic") { vm.composerNow().showsMic }
            val voice = vm.voice!!
            voice.start()
            eventually("the limit") {
                vm
                    .composerNow()
                    .recording
                    ?.live == false
            }
            assertEquals(
                true,
                vm
                    .composerNow()
                    .recording
                    ?.nearEnd,
            )
            voice.release()
            eventually("the voice message") { vm.rows.value.any { it is UserItem && it.voice != null } }
        }

    @Test fun aHoldForAModelThatCantHearRecordsNothing() =
        runBlocking {
            val vm = viewModel(model = plain, recorder = microphone(1))
            eventually("the model is known") {
                vm.handle.name.value
                    .isNotEmpty()
            }
            assertFalse(vm.voice!!.start())
            assertNull(vm.voice!!.take.value)
        }

    @Test fun aSeenHintCanBeShownAgainUntilTheMicIsUsed() =
        runBlocking {
            settings.voice.setSeenMicHint()
            rememberHearing(swift)
            val vm = viewModel(recorder = microphone(1))
            eventually("the mic without its hint") {
                vm.composerNow().showsMic && !vm.composerNow().micHint
            }
            vm.micHint.showAgain()
            eventually("the hint") { vm.composerNow().micHint }
            vm.voice!!.start()
            eventually("the hint is gone") { !vm.composerNow().micHint }
        }

    @Test fun discardingARecordingDeletesItAndARefusedMicSaysWhereToAllowIt() =
        runBlocking {
            rememberHearing(swift)
            val vm = viewModel(recorder = microphone(2))
            eventually("the mic") { vm.composerNow().showsMic }
            vm.voice!!.refused()
            eventually("the line") { vm.limit.value?.action == LimitAction.OpenAppSettings }
            vm.voice!!.allowed()
            vm.voice!!.start()
            eventually("the line goes once the microphone is allowed") { vm.limit.value == null }
            eventually("the recording stopped") {
                vm.voice!!
                    .take.value
                    ?.live == false
            }
            vm.voice!!.discard()
            eventually("the take is let go") { vm.voice!!.take.value == null }
            val folder = audio.file("x").parentFile!!
            eventually("the recording is deleted") { folder.listFiles().orEmpty().isEmpty() }
        }
}
