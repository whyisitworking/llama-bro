package com.suhel.llamabro.demo.designsystem.samples

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.github.takahirom.roborazzi.captureRoboImage
import com.suhel.llamabro.demo.designsystem.foundation.DemoTheme
import com.suhel.llamabro.demo.designsystem.foundation.LocalAnimatorDurationScale
import com.suhel.llamabro.demo.designsystem.foundation.LocalDemoColors
import com.suhel.llamabro.demo.designsystem.foundation.ThemeMode
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Every sample group the debug gallery shows, light and dark, recorded to `src/test/snapshots` and compared on
 * `verifyRoborazziDebug` (D178). Each capture is 360 dp wide at 2x and as tall as its group, up to 2,400 dp: a group
 * that fills the height (a screen, a scroll) takes all of it. Animations are off (the duration scale is 0), so a capture is one fixed frame. Robolectric's
 * native graphics may draw a shader-backed surface (the glass) as its plain fill; the goldens are that rendering.
 */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w360dp-h2400dp-xhdpi")
class SampleSnapshotsTest {
    @get:Rule
    val rule = createComposeRule()

    private fun capture(name: String, samples: @Composable () -> Unit) {
        // one composition per test; keyed on the mode, so the dark capture starts from fresh state
        var mode by mutableStateOf(ThemeMode.Light)
        rule.setContent {
            key(mode) {
                CompositionLocalProvider(LocalAnimatorDurationScale provides 0f) {
                    DemoTheme(mode) {
                        Box(Modifier.width(360.dp).heightIn(max = 2400.dp).background(LocalDemoColors.current.canvas)) {
                            samples()
                        }
                    }
                }
            }
        }
        for (each in listOf(ThemeMode.Light, ThemeMode.Dark)) {
            mode = each
            rule.waitForIdle()
            rule.onRoot().captureRoboImage("src/test/snapshots/$name-${each.name.lowercase()}.png")
        }
    }

    @Test fun theme() = capture("Theme") { ThemeSamples() }

    @Test fun brand() = capture("Brand") { BrandSamples() }

    @Test fun surfaces() = capture("Surfaces") { SurfacesSamples() }

    @Test fun sheet() = capture("Sheet") { SheetSamples() }

    @Test fun fit() = capture("Fit") { FitSamples() }

    @Test fun fitSymbols() = capture("FitSymbols") { FitSymbolSamples() }

    @Test fun modelRows() = capture("ModelRows") { ModelRowSamples() }

    @Test fun downloadPanel() = capture("DownloadPanel") { DownloadPanelSamples() }

    @Test fun actions() = capture("Actions") { ActionsSamples() }

    @Test fun input() = capture("Input") { InputSamples() }

    @Test fun lists() = capture("Lists") { ListsSamples() }

    @Test fun listsSheet() = capture("ListsSheet") { ListsSheetSamples() }

    @Test fun removal() = capture("Removal") { RemovalSamples() }

    @Test fun chatOpen() = capture("ChatOpen") { ChatOpenSamples() }

    @Test fun chatBubbles() = capture("ChatBubbles") { ChatBubbleSamples() }

    @Test fun photoViewer() = capture("PhotoViewer") { PhotoViewerSamples() }

    @Test fun progress() = capture("Progress") { ProgressSamples() }

    @Test fun layout() = capture("Layout") { LayoutSamples() }

    @Test fun gaps() = capture("Gaps") { GapSamples() }

    @Test fun rows() = capture("Rows") { RowsSamples() }

    @Test fun rowsSheet() = capture("RowsSheet") { RowsSheetSamples() }

    @Test fun screen() = capture("Screen") { ScreenSamples() }

    @Test fun voiceMode() = capture("VoiceMode") { VoiceModeSamples() }
}
