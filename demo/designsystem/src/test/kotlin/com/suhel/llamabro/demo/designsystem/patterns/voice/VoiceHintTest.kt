package com.suhel.llamabro.demo.designsystem.patterns.voice

import com.suhel.llamabro.demo.designsystem.R
import org.junit.Assert.assertEquals
import org.junit.Test

/** The line under the talk button (D190): it says only what is true now. */
class VoiceHintTest {
    @Test
    fun speakingSaysTalkToInterruptOnlyWhenTalkingInterrupts() {
        assertEquals(R.string.ds_voice_interrupt, hint(VoicePhase.Speaking, false, false, interruptByTalking = true))
        assertEquals(
            R.string.ds_voice_interrupt_tap,
            hint(VoicePhase.Speaking, false, false, interruptByTalking = false),
        )
    }

    @Test
    fun theOtherPhasesIgnoreTheInterruptSetting() {
        for (interrupts in listOf(true, false)) {
            assertEquals(R.string.ds_voice_how, hint(VoicePhase.Ready, false, false, interrupts))
            assertEquals(R.string.ds_voice_how, hint(VoicePhase.Thinking, false, false, interrupts))
            assertEquals(R.string.ds_voice_pause_send, hint(VoicePhase.Listening, false, true, interrupts))
            assertEquals(R.string.ds_voice_tap_send, hint(VoicePhase.Listening, true, false, interrupts))
            assertEquals(R.string.ds_voice_release, hint(VoicePhase.Listening, false, false, interrupts))
        }
    }
}
