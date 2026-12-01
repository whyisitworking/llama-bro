package com.suhel.llamabro.demo.designsystem.samples

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * What the gallery's groups don't show ([SampleGroupsTest] records those): voice mode's states, and the message bar
 * right to left. Light and dark, recorded to `src/test/snapshots` and compared on
 * `verifyRoborazziDebug` (D178). Each capture is 360 dp wide at 2x and as tall as its group, up to 2,400 dp: a group
 * that fills the height (a screen, a scroll) takes all of it. Animations are off (the duration scale is 0), so a
 * capture is one fixed frame. Robolectric's native graphics may draw a shader-backed surface (the glass) as its plain
 * fill; the goldens are that rendering.
 */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w360dp-h2400dp-xhdpi")
class SampleSnapshotsTest {
    @get:Rule
    val rule = createComposeRule()

    private fun capture(name: String, samples: @Composable () -> Unit) =
        rule.captureLightAndDark(name, content = samples)

    @Test fun composerHeldRightToLeft() =
        capture("ComposerVoice-Rtl") {
            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
                ComposerHeldSamples()
            }
        }

    @Test fun voiceOpening() = voice(VoiceSampleState.Opening)

    @Test fun voiceListening() = voice(VoiceSampleState.Listening)

    @Test fun voiceHearing() = voice(VoiceSampleState.Hearing)

    @Test fun voiceThinking() = voice(VoiceSampleState.Thinking)

    @Test fun voiceSpeaking() = voice(VoiceSampleState.Speaking)

    @Test fun voiceSpeakingMuted() = voice(VoiceSampleState.SpeakingMuted)

    @Test fun voiceMuted() = voice(VoiceSampleState.Muted)

    @Test fun voiceMutedQuiet() = voice(VoiceSampleState.MutedQuiet)

    @Test fun voiceProblem() = voice(VoiceSampleState.Problem)

    @Test fun voiceLargeFont() =
        capture("VoiceMode-LargeFont") {
            val density = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(density.density, 2f)) {
                Box(
                    Modifier.fillMaxWidth().height(VOICE_SAMPLE_HEIGHT.dp),
                ) { VoiceModeSample(VoiceSampleState.Speaking) }
            }
        }

    /** One golden for [state]: a phone's size, as the view is on it (D191). */
    private fun voice(state: VoiceSampleState) =
        capture("VoiceMode-$state") {
            Box(Modifier.fillMaxWidth().height(VOICE_SAMPLE_HEIGHT.dp)) { VoiceModeSample(state) }
        }
}
