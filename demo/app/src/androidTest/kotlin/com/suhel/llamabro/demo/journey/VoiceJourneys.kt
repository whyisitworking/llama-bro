package com.suhel.llamabro.demo.journey

import android.Manifest
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import com.suhel.llamabro.demo.models.Catalog
import com.suhel.llamabro.demo.testing.ScriptedVoice
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test

/**
 * The message bar's mic (D192), on the fake engine with a scripted microphone, once the model has said it hears: a hold
 * records a voice message (D76), which the model answers when the finger lifts, and a tap dictates (D140, D193).
 */
class VoiceJourneys : Journey() {
    private val swift = Catalog.picks[0].key

    /**
     * A test can't answer the system's permission dialog: the microphone is granted first. A phone whose system refuses
     * the shell that grant (F150) can't record here, so these journeys are skipped there, and say why.
     */
    @Before fun allowMicrophone() {
        assumeTrue(
            "this phone refuses to grant the microphone to the test (F150): no recording to drive",
            Robot().grant(Manifest.permission.RECORD_AUDIO),
        )
    }

    /** A finger on the mic, past the long-press timeout. It stays down, and the mic changes under it. */
    private fun holdMic() {
        seeDescription("Dictate")
        compose.onNodeWithContentDescription("Dictate").performTouchInput { down(center) }
        compose.mainClock.advanceTimeBy(HOLD_MILLIS)
        // the scripted voice ends after a second, as a call would end it
        seeDescription("Recording stopped")
    }

    private fun lift() = compose.onNodeWithTag("composer").performTouchInput { up() }

    /** A chat whose model has said, on its load, that it hears: with the bar empty, the mic takes Send's place. */
    private fun openChat() {
        world.engine.supportsAudio = true
        onPhone(swift)
        world.engine.reply { content("Hello, I'm listening") }
        see("What's on your mind?")
        send("hi")
        see("Hello, I'm listening")
    }

    @Test fun aVoiceMessageIsRecordedSentAndAnswered() {
        openChat()
        world.engine.reply { content("You sound cheerful") }
        holdMic()
        see("Slide to cancel")
        shot("1-recording-held")
        lift()
        seeDescription("Voice message, 0:01")
        see("You sound cheerful")
        shot("2-voice-message-answered")
        tapDescription("Play")
        seeDescription("Pause")
    }

    @Test fun aRecordingByTheMicsActionWaitsForSend() {
        openChat()
        world.engine.reply { content("You sound cheerful") }
        seeDescription("Dictate")
        compose.onNodeWithContentDescription("Dictate").performSemanticsAction(SemanticsActions.OnLongClick)
        seeDescription("Discard the recording")
        seeDescription("Recording stopped")
        shot("1-recording-waits")
        tapDescription("Send the voice message")
        seeDescription("Voice message, 0:01")
        see("You sound cheerful")
    }

    @Test fun aDiscardedRecordingLeavesNothingBehind() {
        openChat()
        holdMic()
        // past the distance that cancels (DemoSize.slideToCancel)
        compose.onNodeWithTag("composer").performTouchInput { moveBy(Offset(-SLIDE_DP.dp.toPx(), 0f)) }
        seeDescription("Dictate") // the bar is back to its mic
        lift()
        compose.waitForIdle()
        compose.onAllNodesWithContentDescription("Voice message", substring = true).assertCountEquals(0)
    }

    @Test fun aTapDictatesAndAPauseWritesTheWords() {
        // longer than the pause that ends a dictation (D193)
        world.microphone = { ScriptedVoice(after = 40) }
        // a model with no transcription session: a piece at the pause may be transcribed, then the whole recording
        repeat(2) { world.engine.transcript("Call the bank tomorrow.") }
        openChat()
        tapDescription("Dictate")
        see("Call the bank tomorrow.")
        // the words are in the bar to edit and send, so Send has its place again
        seeDescription("Send")
        shot("1-dictated")
    }

    private companion object {
        /** Past the longest of Android's touch and hold delays. */
        const val HOLD_MILLIS = 2_000L
        const val SLIDE_DP = 140
    }
}
