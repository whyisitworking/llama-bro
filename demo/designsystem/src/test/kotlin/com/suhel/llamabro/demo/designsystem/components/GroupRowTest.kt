package com.suhel.llamabro.demo.designsystem.components

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.DpRect
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.height
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.suhel.llamabro.demo.designsystem.foundation.DemoTheme
import com.suhel.llamabro.demo.designsystem.foundation.ThemeMode
import com.suhel.llamabro.demo.designsystem.patterns.library.DocumentRow
import com.suhel.llamabro.demo.designsystem.patterns.library.DocumentState
import com.suhel.llamabro.demo.designsystem.patterns.models.DownloadPanel
import com.suhel.llamabro.demo.designsystem.patterns.models.DownloadRow
import com.suhel.llamabro.demo.designsystem.patterns.models.DownloadStage
import com.suhel.llamabro.demo.designsystem.patterns.models.DownloadView
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** The one list style: one card, its dividers where the rows' text starts, and a question in its row's place. */
@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "w411dp-h891dp")
class GroupRowTest {
    @get:Rule
    val rule = createComposeRule()

    private fun show(content: @Composable () -> Unit) =
        rule.setContent { DemoTheme(ThemeMode.Light) { Column(Modifier.width(360.dp)) { content() } } }

    @Test
    fun aRowsPlaceSaysWhichEndsItIsAt() {
        assertEquals(listOf(GroupPlace.Only), listOf(GroupPlace.of(0, 1)))
        assertEquals(
            listOf(GroupPlace.First, GroupPlace.Middle, GroupPlace.Last),
            (0..2).map { GroupPlace.of(it, 3) },
        )
    }

    @Test
    fun rowsDrawnOneByOneMeetWithADividerBetweenThemAndNoneOverTheFirst() {
        show {
            for (index in 0..2) {
                GroupRow(GroupPlace.of(index, 3), Modifier.testTag("row$index")) { ListRow("Row $index") }
            }
        }
        rule.onAllNodesWithTag(DsTags.GROUP_DIVIDER, useUnmergedTree = true).assertCountEquals(2)
        for (index in 0..1) {
            val above = rule.onNodeWithTag("row$index").getBoundsInRoot()
            val below = rule.onNodeWithTag("row${index + 1}").getBoundsInRoot()
            assertEquals("no gap under row $index", above.bottom.value, below.top.value, 0.5f)
        }
    }

    /** Rule 4, for every way a row can start. */
    @Test
    fun aDividerStartsWhereItsRowsTextDoes() {
        var inset by mutableStateOf(DividerInset.Edge)
        show {
            GroupedList(dividerInset = inset) {
                for (name in listOf("First", "Second")) {
                    row {
                        when (inset) {
                            DividerInset.Edge -> ListRow(name)
                            DividerInset.Text -> ListRow(name, leading = DemoIcons.Document)
                            DividerInset.Choice -> ChoiceRow(name, selected = false, onClick = {})
                            DividerInset.Ring -> DownloadRow(name, running, {}, {})
                        }
                    }
                }
            }
        }
        for (each in DividerInset.entries) {
            inset = each
            rule.waitForIdle()
            val divider = rule.onNodeWithTag(DsTags.GROUP_DIVIDER, useUnmergedTree = true).getBoundsInRoot()
            val text = rule.onNodeWithText("Second", useUnmergedTree = true).getBoundsInRoot()
            assertEquals("$each", text.left.value, divider.left.value, 0.5f)
        }
    }

    @Test
    fun aQuestionTakesItsRowsPlaceAndItsAnswersAreItsOwn() {
        var asking by mutableStateOf(true)
        val answers = mutableListOf<String>()
        show {
            val question =
                RowQuestion(
                    "Make a new key?",
                    TextAction("New key") { answers += "confirm" },
                    onCancel = { answers += "cancel" },
                    detail = "Computers using this one disconnect.",
                    danger = false,
                )
            AskInPlace(question.takeIf { asking }) { Text("The row") }
        }
        rule.onNodeWithText("The row").assertDoesNotExist()
        rule.onNodeWithText("Computers using this one disconnect.").assertIsDisplayed()
        rule.onNodeWithText("Cancel").performClick()
        assertEquals(listOf("cancel"), answers)
        asking = false
        rule.waitForIdle()
        rule.onNodeWithText("The row").assertIsDisplayed()
        rule.onNodeWithText("Make a new key?").assertDoesNotExist()
    }

    /** A no-break space keeps a name with its size on screen; read aloud and found, it is a plain one. */
    @Test
    fun aQuestionIsReadWithPlainSpaces() {
        show { AskInPlace(RowQuestion("Remove Qwen3.5\u00A04B?", TextAction("Remove") {}, onCancel = {})) {} }
        rule.onNodeWithText("Remove Qwen3.5 4B?").assertIsDisplayed()
    }

    /** Rule 5: what is beside more than two lines is on the first one, and beside two it is centred on both. */
    @Test
    fun whatIsBesideATallRowIsOnItsFirstLine() {
        var long by mutableStateOf(false)
        val words = { if (long) "The main processor: slower, but every phone there is has one of these" else "Fast" }
        show {
            GroupRow(GroupPlace.Only, Modifier.testTag("choice")) {
                ChoiceRow("CPU", selected = true, onClick = {}, subtitle = words())
            }
        }
        for (each in listOf(false, true)) {
            long = each
            rule.waitForIdle()
            val radio = rule.onNodeWithTag(RADIO, useUnmergedTree = true).getBoundsInRoot()
            assertBeside("the radio mark", radio, "CPU", "choice", tall = each)
        }
    }

    /** Rule 5: in rows that change as the person watches, nothing beside the words moves, and one line may be two. */
    @Test
    fun aRowThatChangesKeepsItsEndsAndItsRoom() {
        val lines = listOf("1.0 of 3.4 GB", "1.0 of 3.4 GB, and that is all until tomorrow morning", LONG_REASON)
        var words by mutableStateOf(lines[0])
        show {
            GroupRow(GroupPlace.Only, Modifier.testTag("download")) {
                DownloadRow("Llama 3.2 3B", running.copy(detail = words), {}, {})
            }
            GroupRow(GroupPlace.Only, Modifier.testTag("document")) {
                DocumentRow(
                    "Fern care guide",
                    DocumentState.Adding(words, 0.4f, onCancel = {}, cancelLabel = "Stop adding it"),
                )
            }
        }
        val marks =
            listOf(
                "download" to "Pause",
                "download" to "Cancel the download of Llama 3.2 3B",
                "document" to "Stop adding it",
            )
        val rows = {
            listOf("download", "document").map {
                rule
                    .onNodeWithTag(it)
                    .getBoundsInRoot()
                    .height.value
            }
        }
        // within its own row: the document's is pushed down by a taller download's
        val places = {
            marks.map { (row, mark) ->
                val top = rule.onNodeWithTag(row).getBoundsInRoot().top
                (rule.onNodeWithContentDescription(mark).getBoundsInRoot().top - top).value
            }
        }
        rule.waitForIdle()
        val (heights, before) = rows() to places()
        words = lines[1]
        rule.waitForIdle()
        assertEquals("two lines", heights, rows())
        assertEquals("two lines", before, places())
        words = lines[2]
        rule.waitForIdle()
        assertTrue("this one needs more room", rows()[0] > heights[0])
        assertEquals("more lines", before, places())
    }

    private fun assertBeside(
        what: String,
        mark: DpRect,
        title: String,
        row: String,
        tall: Boolean,
    ) {
        val line = rule.onNodeWithText(title, useUnmergedTree = true).getBoundsInRoot()
        val whole = rule.onNodeWithTag(row).getBoundsInRoot()
        // a line is 24 dp, whatever this font's own height
        val expected = if (tall) line.top.value + HALF_LINE else (whole.top + whole.bottom).value / 2
        assertEquals("$what, tall $tall", expected, (mark.top + mark.bottom).value / 2, 1f)
    }

    /** Rule 16: a screen reader hears what the ✕ does, and of which download. */
    @Test
    fun aCrossIsNamedForWhatItDoes() {
        var stage by mutableStateOf(DownloadStage.Downloading)
        show {
            DownloadRow("Gemma 3 4B", running.copy(stage = stage), {}, {})
            DownloadPanel(running.copy(stage = stage), {}, {})
        }
        for (each in DownloadStage.entries) {
            stage = each
            rule.waitForIdle()
            val stopped = each == DownloadStage.Stopped
            val inRow = if (stopped) "Remove the download of Gemma 3 4B" else "Cancel the download of Gemma 3 4B"
            rule.onNodeWithContentDescription(inRow).assertIsDisplayed()
            rule.onNodeWithContentDescription(if (stopped) "Remove download" else "Cancel download").assertIsDisplayed()
        }
    }

    private companion object {
        const val RADIO = DsTags.RADIO_MARK
        const val HALF_LINE = 12f
        const val LONG_REASON =
            "The connection dropped while the last part of the file was on its way, and it may take another hour or " +
                "so to come back, so 1.0 of 3.4 GB are kept until then"
    }

    private val running = DownloadView(DownloadStage.Downloading, "Q4_K_M", 0.3f, "1.0 of 3.4 GB")
}
