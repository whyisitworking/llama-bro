package com.suhel.llamabro.demo.designsystem.patterns.voice

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.suhel.llamabro.demo.designsystem.R
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test
import org.junit.runner.RunWith

/** The state line and the hint under the mic (D191): each says only what is true in that state. */
@RunWith(AndroidJUnit4::class)
class VoiceHintTest {
    private fun state(phase: VoicePhase, mutedBy: MicOff? = null, hearing: Boolean = false) =
        VoiceViewState("Model", "female", phase, mutedBy = mutedBy, hearing = hearing)

    private val resources = ApplicationProvider.getApplicationContext<Context>().resources

    private fun words(s: VoiceViewState) = line(resources, s)

    @Test
    fun theLineNamesThePhaseOrWhyTheMicIsOff() {
        assertEquals(resources.getString(R.string.ds_voice_opening), words(state(VoicePhase.Opening)))
        assertEquals(resources.getString(R.string.ds_voice_listening), words(state(VoicePhase.Listening)))
        assertEquals(
            resources.getString(R.string.ds_voice_listening),
            words(state(VoicePhase.Listening, hearing = true)),
        )
        assertEquals(resources.getString(R.string.ds_voice_thinking), words(state(VoicePhase.Thinking)))
        assertEquals(resources.getString(R.string.ds_voice_speaking), words(state(VoicePhase.Speaking)))
        assertEquals(resources.getString(R.string.ds_voice_speaking), words(state(VoicePhase.Speaking, MicOff.You)))
        assertEquals(resources.getString(R.string.ds_voice_muted), words(state(VoicePhase.Idle, MicOff.You)))
        assertEquals("Muted: nothing said for 2 minutes", words(state(VoicePhase.Idle, MicOff.Quiet)))
        assertEquals(resources.getString(R.string.ds_voice_muted_noise), words(state(VoicePhase.Idle, MicOff.Noise)))
        assertEquals(
            resources.getString(R.string.ds_voice_not_listening),
            words(state(VoicePhase.Idle, MicOff.Problem)),
        )
    }

    @Test
    fun theQuietLineSaysHowManyMinutesTheEarWaits() {
        fun quiet(minutes: Int) =
            words(VoiceViewState("Model", null, VoicePhase.Idle, mutedBy = MicOff.Quiet, quietMinutes = minutes))
        assertEquals("Muted: nothing said for a minute", quiet(1))
        assertEquals("Muted: nothing said for 3 minutes", quiet(3))
    }

    @Test
    fun idleWithTheMicOnIsTheMomentBeforeItListensNotMuted() {
        assertEquals(resources.getString(R.string.ds_voice_opening), words(state(VoicePhase.Idle)))
        assertEquals(R.string.ds_voice_hint_opening, hint(state(VoicePhase.Idle)))
    }

    @Test
    fun theHintSaysWhatToDoInEachState() {
        assertEquals(R.string.ds_voice_hint_opening, hint(state(VoicePhase.Opening)))
        assertEquals(R.string.ds_voice_hint_muted, hint(state(VoicePhase.Opening, MicOff.You)))
        assertEquals(R.string.ds_voice_hint_listen, hint(state(VoicePhase.Listening)))
        assertEquals(R.string.ds_voice_hint_hearing, hint(state(VoicePhase.Listening, hearing = true)))
        assertEquals(R.string.ds_voice_hint_stop, hint(state(VoicePhase.Thinking)))
        assertEquals(R.string.ds_voice_hint_stop, hint(state(VoicePhase.Thinking, MicOff.You)))
        assertEquals(R.string.ds_voice_hint_interrupt, hint(state(VoicePhase.Speaking)))
        assertEquals(R.string.ds_voice_hint_stop, hint(state(VoicePhase.Speaking, MicOff.You)))
        for (why in MicOff.entries) assertEquals(R.string.ds_voice_hint_muted, hint(state(VoicePhase.Idle, why)))
    }

    @Test
    fun noStateNamesTheOldControls() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val old = listOf("hold", "release", "hands-free", "tap to", "tap or")
        for (phase in VoicePhase.entries) {
            for (why in listOf<MicOff?>(null) + MicOff.entries) {
                for (hearing in listOf(false, true)) {
                    val s = state(phase, why, hearing)
                    for (text in listOf(
                        line(context.resources, s),
                        context.getString(hint(s)),
                    ).map { it.lowercase() }) {
                        assertFalse("$text in $s", old.any { it in text })
                    }
                }
            }
        }
    }
}
