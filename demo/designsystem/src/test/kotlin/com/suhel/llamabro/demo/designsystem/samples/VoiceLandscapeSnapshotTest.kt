package com.suhel.llamabro.demo.designsystem.samples

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Voice mode's view in a phone's landscape window (D191), recorded like the other samples (D178). */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w780dp-h360dp-xhdpi")
class VoiceLandscapeSnapshotTest {
    @get:Rule
    val rule = createComposeRule()

    @Test fun landscape() =
        rule.captureLightAndDark("VoiceMode-Landscape", width = 780.dp) {
            Box(Modifier.fillMaxSize()) { VoiceModeSample(VoiceSampleState.Speaking) }
        }
}
