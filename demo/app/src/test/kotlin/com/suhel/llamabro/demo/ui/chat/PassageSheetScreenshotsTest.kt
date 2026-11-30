package com.suhel.llamabro.demo.ui.chat

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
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
import com.suhel.llamabro.demo.designsystem.foundation.DemoSpacing
import com.suhel.llamabro.demo.designsystem.foundation.DemoTheme
import com.suhel.llamabro.demo.designsystem.foundation.LocalDemoColors
import com.suhel.llamabro.demo.designsystem.foundation.ThemeMode
import com.suhel.llamabro.demo.ui.library.DocumentSheetContent
import com.suhel.llamabro.demo.ui.library.DocumentView
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * The source sheet of a Library hit, with the document's Markdown drawn and the passage on the soft accent, and the
 * sheet a Library row opens: goldens in `src/test/snapshots`, light and dark, as the Library page's.
 */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w360dp-h900dp-xhdpi")
class PassageSheetScreenshotsTest {
    @get:Rule
    val rule = createComposeRule()

    // a passage the Library's search found: no reply cites it, so no [n] in its title; a reply's differs by that alone
    @Test fun passageOfALibraryHit() =
        capture("PassageSheet-LibraryHit") { PassageSheetContent(ChatPreviewData.passage.copy(number = null)) }

    @Test fun documentSheet() =
        capture("DocumentSheet") {
            DocumentSheetContent(
                DocumentView(
                    "Fern care guide",
                    "fern care.md",
                    Markdown.parsePage(
                        "# Care guide\n\n## Watering\n\nWater the fern when the top inch of soil is dry.\n\n" +
                            "- once a week\n- less in winter\n\n## Light\n\nBright, indirect light.",
                    ),
                    note = null,
                ),
            )
        }

    private fun capture(
        name: String,
        content: @androidx.compose.runtime.Composable androidx.compose.foundation.layout.ColumnScope.() -> Unit,
    ) {
        var mode by mutableStateOf(ThemeMode.Light)
        rule.setContent {
            key(mode) {
                DemoTheme(mode) {
                    Box(Modifier.width(360.dp).background(LocalDemoColors.current.canvas)) {
                        Column(Modifier.padding(DemoSpacing.gutter), content = content)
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
}
