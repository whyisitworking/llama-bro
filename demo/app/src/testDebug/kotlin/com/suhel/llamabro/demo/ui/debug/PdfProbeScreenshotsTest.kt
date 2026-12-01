package com.suhel.llamabro.demo.ui.debug

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.github.takahirom.roborazzi.RoborazziOptions
import com.github.takahirom.roborazzi.RoborazziTaskType
import com.github.takahirom.roborazzi.captureRoboImage
import com.suhel.llamabro.demo.designsystem.foundation.DemoTheme
import com.suhel.llamabro.demo.designsystem.foundation.LocalDemoColors
import com.suhel.llamabro.demo.designsystem.foundation.ThemeMode
import com.suhel.llamabro.demo.library.PdfReadPath
import java.io.File
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Draws the PDF probe screen with made-up results, light and dark, to `build/pdf-probe-shots` with the design system's
 * own capture (Roborazzi), told to record. They are pictures to look at, not goldens: nothing is compared. The folder
 * is a build output, so the images are not produced when Gradle restores this test from its cache; rerun it with
 * `--rerun` to get them. The test checks that both images were written and that dark is not light.
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35], qualifiers = "w360dp-h1200dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class PdfProbeScreenshotsTest {
    @get:Rule val rule = createComposeRule()

    @Test fun lightAndDark() {
        val device = PdfProbeDevice("17", 37, 13, PdfReadPath.Renderer.label)
        var mode by mutableStateOf(ThemeMode.Light)
        rule.setContent {
            key(mode) {
                DemoTheme(mode) {
                    Box(Modifier.background(LocalDemoColors.current.canvas)) {
                        PdfProbeContent(device, samplePdfRows, busy = true, pickStart = 0, onChoose = {}, onClose = {})
                    }
                }
            }
        }
        val shots =
            ThemeMode.entries.filter { it != ThemeMode.System }.map { each ->
                mode = each
                rule.waitForIdle()
                File(FOLDER, "pdf-probe-${each.name.lowercase()}.png").also {
                    rule.onRoot().captureRoboImage(it.path, RoborazziOptions(taskType = RoborazziTaskType.Record))
                }
            }
        assertTrue(shots.all { it.length() > 0 })
        assertNotEquals(shots[0].readBytes().toList(), shots[1].readBytes().toList())
    }

    private companion object {
        const val FOLDER = "build/pdf-probe-shots"
    }
}
