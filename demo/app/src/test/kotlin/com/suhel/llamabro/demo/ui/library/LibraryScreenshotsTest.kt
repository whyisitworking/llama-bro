package com.suhel.llamabro.demo.ui.library

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.github.takahirom.roborazzi.captureRoboImage
import com.suhel.llamabro.demo.designsystem.foundation.DemoTheme
import com.suhel.llamabro.demo.designsystem.foundation.LocalDemoColors
import com.suhel.llamabro.demo.designsystem.foundation.ThemeMode
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * The Library page in every state of docs/design/demo-app.md §4, light and dark, and the busiest states at twice the
 * font size: one golden each in `src/test/snapshots`, recorded with `recordRoborazziDebug` and compared by
 * `verifyRoborazziDebug`, as the design system's samples are (D178). The page draws from the same states as its
 * previews ([libraryStates]); the view model's tests say what words each state carries. 360 dp wide at 2x, and Robolectric's native graphics draw the glass as its plain fill.
 */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w360dp-h2400dp-xhdpi")
class LibraryScreenshotsTest {
    @get:Rule
    val rule = createComposeRule()

    // a lean set: each distinct state once (near-duplicates are previews only), light and dark
    private val goldens =
        listOf(
            "NoEmbedder",
            "EmbedderStopped",
            "ReadyEmpty",
            "Importing",
            "FailedImport",
            "DoesNotFitLoaded",
            "AnotherEmbedderBuiltIt",
            "RemovingADocument",
            "Searching",
        )

    // these hold the most, so they are the ones drawn at twice the font size
    private val busiest = listOf("Importing", "FailedImport", "AnotherEmbedderBuiltIt")

    private fun states(names: List<String>) = names.map { name -> libraryStates.first { it.name == name } }

    @Test fun everyState() = capture(states(goldens), "Library", fontScale = 1f)

    @Test fun busiestStatesAtLargeFont() = capture(states(busiest), "Library-LargeFont", fontScale = 2f)

    private fun capture(states: List<LibraryPreview>, name: String, fontScale: Float) {
        var mode by mutableStateOf(ThemeMode.Light)
        var state by mutableStateOf(states.first())
        rule.setContent {
            // fresh state for every capture: a question asked in one must not be remembered by the next
            key(mode, state) {
                val density = LocalDensity.current
                CompositionLocalProvider(LocalDensity provides Density(density.density, fontScale)) {
                    DemoTheme(mode) {
                        Box(
                            Modifier
                                .width(
                                    360.dp,
                                ).height(heightOf(state, fontScale))
                                .background(LocalDemoColors.current.canvas),
                        ) {
                            LibraryContent(
                                state.page,
                                LibraryActions(onBack = {}),
                                asking = state.asking,
                                query = state.query,
                            )
                        }
                    }
                }
            }
        }
        for (each in listOf(ThemeMode.Light, ThemeMode.Dark)) {
            for (preview in states) {
                mode = each
                state = preview
                // the search field's hairline sweeps for as long as it looks: one frame of it, a moment into the sweep
                val sweeping = preview.page.search is SearchOutcome.Searching
                rule.mainClock.autoAdvance = !sweeping
                rule.waitForIdle()
                if (sweeping) rule.mainClock.advanceTimeBy(SWEEP_FRAME_MILLIS)
                rule.onRoot().captureRoboImage("src/test/snapshots/$name-${preview.name}-${each.name.lowercase()}.png")
            }
        }
        rule.mainClock.autoAdvance = true
    }

    // tall enough for the whole page above its bar, so a golden shows every line of it
    private fun heightOf(preview: LibraryPreview, fontScale: Float): Dp =
        when {
            fontScale > 1f -> 2400.dp
            preview.page.items.size > ROWS_IN_A_SCREEN -> 1000.dp
            else -> 800.dp
        }

    private companion object {
        const val ROWS_IN_A_SCREEN = 4
        const val SWEEP_FRAME_MILLIS = 300L
    }
}
