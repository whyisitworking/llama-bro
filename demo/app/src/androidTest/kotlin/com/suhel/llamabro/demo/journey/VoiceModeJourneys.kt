package com.suhel.llamabro.demo.journey

import android.Manifest
import androidx.compose.ui.test.ExperimentalTestApi
import com.suhel.llamabro.demo.models.Catalog
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test

/**
 * Voice mode (D100, D191), on the fake engine with a scripted room and a paced, silent speaker: the voice-mode button
 * appears once the model has said it talks, the microphone is on and a pause sends a turn, the reply is captioned, the
 * mic mutes and hears nothing, the llama stops a reply, and back in the chat the turn is a captioned voice message and
 * the reply plays again.
 */
@OptIn(ExperimentalTestApi::class)
class VoiceModeJourneys : Journey() {
    private val omni = Catalog.suggested.first { it.talks }.key

    /** As for voice messages: the microphone is granted first, or the journey is skipped and says why (F150). */
    @Before fun allowMicrophone() {
        assumeTrue(
            "this phone refuses to grant the microphone to the test (F150): no voice to drive",
            Robot().grant(Manifest.permission.RECORD_AUDIO),
        )
    }

    /** A chat on [omni] with a first exchange, then voice mode open and listening. */
    private fun openVoiceMode(voices: List<String>) {
        world.engine.supportsAudio = true
        world.engine.voices = voices
        onPhone(omni)
        world.engine.reply { content("Hello") }
        see("What's on your mind?")
        send("hi")
        see("Hello")
        // the model said it talks on its load: with the bar empty, the voice-mode button takes Send's place
        tapDescription("Talk with the model")
        seeTag("voice_mode")
    }

    @Test fun aSpokenTurnIsAnsweredAloudAndKeptInTheChat() {
        world.engine.transcript("Tell me a short story.")
        world.engine.voiceReply {
            text("The keeper finds a bottle. ")
            audio(ShortArray(4_800))
            text("Inside is a map.")
        }
        openVoiceMode(listOf("female", "male"))
        see("Talk, then pause to send")
        see("Voice: female")
        shot("1-voice-ready")
        world.room.say()
        see("Inside is a map.", substring = true)
        see("Tell me a short story.")
        shot("2-voice-captioned")
        tapDescription("Close voice mode")
        gone("Talk, then pause to send")
        // the turn is a voice message with its caption, and the reply plays again
        seeDescription("Voice message")
        see("Tell me a short story.")
        seeDescription("Play the reply")
        shot("3-voice-in-the-chat")
    }

    @Test fun theMicMutesAndNothingIsHeardUntilItIsOn() {
        world.engine.transcript("What time is it?")
        world.engine.voiceReply { text("It is late.") }
        openVoiceMode(listOf("female"))
        see("Listening")
        seeDescription("Microphone")
        tapDescription("Microphone")
        see("Muted")
        see("Tap the mic to talk")
        // said to a muted phone: nothing is heard, so nothing is sent
        world.room.say()
        Thread.sleep(HEARD_MILLIS)
        gone("What time is it?")
        gone("Thinking")
        gone("It is late.", substring = true)
        tapDescription("Microphone")
        see("Listening")
        world.room.say()
        see("It is late.", substring = true)
        see("What time is it?")
    }

    @Test fun tappingTheLlamaStopsTheReply() {
        world.engine.transcript("Tell me a long story.")
        // two seconds of speech, played at its own pace, and a reply the server is still making: a stop cancels it
        world.engine.voiceReply {
            text("Once upon a time.")
            audio(ShortArray(48_000))
            holdUntilCancelled()
        }
        openVoiceMode(listOf("female"))
        see("Talk, then pause to send")
        world.room.say()
        see("Speaking")
        see("Talk or tap the llama to interrupt")
        tapDescription("Stop the reply")
        see("Listening")
        tapDescription("Close voice mode")
        // what the reply said is kept in the chat, marked as stopped
        see("Once upon a time.", substring = true)
        see("Stopped")
    }

    private companion object {
        /** Long enough for a turn said to a muted phone to have been sent, had anything heard it. */
        const val HEARD_MILLIS = 2_000L
    }
}
