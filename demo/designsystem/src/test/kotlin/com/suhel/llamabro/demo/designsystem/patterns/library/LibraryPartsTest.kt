package com.suhel.llamabro.demo.designsystem.patterns.library

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.height
import androidx.compose.ui.unit.width
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.github.takahirom.roborazzi.RoborazziOptions
import com.github.takahirom.roborazzi.RoborazziTaskType
import com.github.takahirom.roborazzi.captureRoboImage
import com.suhel.llamabro.demo.designsystem.components.DemoIcons
import com.suhel.llamabro.demo.designsystem.components.DividerInset
import com.suhel.llamabro.demo.designsystem.components.DsTags
import com.suhel.llamabro.demo.designsystem.components.GroupedList
import com.suhel.llamabro.demo.designsystem.components.ListRow
import com.suhel.llamabro.demo.designsystem.components.RowAction
import com.suhel.llamabro.demo.designsystem.components.RowCopyAction
import com.suhel.llamabro.demo.designsystem.components.RowFoldMark
import com.suhel.llamabro.demo.designsystem.components.RowValue
import com.suhel.llamabro.demo.designsystem.components.TextAction
import com.suhel.llamabro.demo.designsystem.foundation.DarkDemoColors
import com.suhel.llamabro.demo.designsystem.foundation.DemoSize
import com.suhel.llamabro.demo.designsystem.foundation.DemoSpacing
import com.suhel.llamabro.demo.designsystem.foundation.DemoTheme
import com.suhel.llamabro.demo.designsystem.foundation.LightDemoColors
import com.suhel.llamabro.demo.designsystem.foundation.LocalAnimatorDurationScale
import com.suhel.llamabro.demo.designsystem.foundation.ThemeMode
import com.suhel.llamabro.demo.designsystem.layout.PageActionBar
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import javax.imageio.ImageIO
import kotlin.math.abs

/**
 * The Library's parts (D218): the document row in each state, named and merged for a screen reader, one trailing edge
 * for icon buttons and text actions, its edge cases (long names, large font, right to left, both themes), the divider's
 * inset and the page's bar.
 */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w360dp-h900dp-xhdpi")
class LibraryPartsTest {
    @get:Rule
    val rule = createComposeRule()

    private val removal =
        DocumentRemoval(
            ask = { asked++ },
            question = "Remove Fern care guide?",
            detail = "Its passages leave the library.",
            confirm = TextAction("Remove") { removed++ },
            cancel = { cancelled++ },
        )
    private var asked = 0
    private var removed = 0
    private var cancelled = 0
    private var stopped = 0
    private var dismissed = 0

    private fun show(
        mode: ThemeMode = ThemeMode.Light,
        fontScale: Float = 1f,
        direction: LayoutDirection = LayoutDirection.Ltr,
        content: @Composable () -> Unit,
    ) {
        rule.setContent {
            val density = LocalDensity.current
            CompositionLocalProvider(
                LocalDensity provides Density(density.density, fontScale),
                LocalLayoutDirection provides direction,
                LocalAnimatorDurationScale provides 0f,
            ) { DemoTheme(mode) { Column(Modifier.width(360.dp).testTag("page"), content = { content() }) } }
        }
    }

    private fun SemanticsNodeInteraction.layout(): TextLayoutResult {
        val results = mutableListOf<TextLayoutResult>()
        fetchSemanticsNode()
            .config
            .getOrNull(SemanticsActions.GetTextLayoutResult)
            ?.action
            ?.invoke(results)
        return results.single()
    }

    private fun states(title: String = "Fern care guide") =
        listOf(
            DocumentState.Ready("Markdown · 6 passages", removal),
            DocumentState.Adding("Indexing · 16 of 40 passages", 0.4f, onCancel = { stopped++ }),
            DocumentState.Waiting("Waiting", onCancel = { stopped++ }),
            DocumentState.Failed("Couldn't add.", "It has no text.", onDismiss = { dismissed++ }),
        ).map { title to it }

    @Test
    fun everyIconButtonIsNamedForItsDocument() {
        val titles = listOf("Fern", "Meeting", "Travel", "Scan")
        show { Column { states().forEachIndexed { i, (_, state) -> DocumentRow(titles[i], state) } } }
        val names =
            listOf(
                "Remove Fern",
                "Stop adding Meeting",
                "Stop adding Travel",
                "Clear the failed import of Scan",
            )
        for (name in names) rule.onNodeWithContentDescription(name).assertHasClickAction()
    }

    @Test
    fun aStateCanNameItsButtonItself() {
        show {
            DocumentRow(
                "BGE Small",
                DocumentState.Adding("Downloading · 12 of 36 MB", 0.3f, {}, "Stop getting BGE Small"),
            )
        }
        rule.onNodeWithContentDescription("Stop getting BGE Small").assertHasClickAction()
    }

    @Test
    fun everyButtonDoesWhatItsNameSays() {
        val titles = listOf("Fern", "Meeting", "Travel", "Scan")
        show { Column { states().forEachIndexed { i, (_, state) -> DocumentRow(titles[i], state) } } }
        rule.onNodeWithContentDescription("Remove Fern").performClick()
        rule.onNodeWithContentDescription("Stop adding Meeting").performClick()
        rule.onNodeWithContentDescription("Stop adding Travel").performClick()
        rule.onNodeWithContentDescription("Clear the failed import of Scan").performClick()
        assertEquals(1, asked)
        assertEquals(2, stopped)
        assertEquals(1, dismissed)
    }

    @Test
    fun aWaitingRowAnnouncesNoProgressAndSaysWaiting() {
        show { DocumentRow("Travel", DocumentState.Waiting("Waiting", onCancel = {})) }
        val merged = rule.onNodeWithText("Travel").fetchSemanticsNode()
        assertTrue(merged.config.getOrNull(SemanticsProperties.ProgressBarRangeInfo) == null)
        assertEquals(
            listOf("Travel", "Waiting"),
            merged.config
                .getOrNull(SemanticsProperties.Text)
                .orEmpty()
                .map { it.text },
        )
    }

    @Test
    fun aRowThatCannotBeRemovedOrStoppedHasNoButton() {
        show {
            Column {
                DocumentRow("Fern", DocumentState.Ready("Markdown · 6 passages", removal = null))
                DocumentRow("Index", DocumentState.Adding("Rebuilding · 4 of 9 passages", 0.4f, onCancel = null))
            }
        }
        rule.onNodeWithContentDescription("Remove Fern").assertDoesNotExist()
        rule.onNodeWithContentDescription("Stop adding Index").assertDoesNotExist()
        rule.onNodeWithText("Fern").assertExists()
        rule.onNodeWithText("Index").assertExists()
    }

    @Test
    fun aReadyRowOpensFromItsWordsAndTheDeleteGlyphStaysItsOwnButton() {
        var opened = 0
        show { DocumentRow("Fern", DocumentState.Ready("Markdown · 6 passages", removal), onOpen = { opened++ }) }
        rule.onNodeWithText("Fern").performClick()
        assertEquals(1, opened)
        assertEquals(0, asked)
        rule.onNodeWithContentDescription("Remove Fern").performClick()
        assertEquals(1, opened)
        assertEquals(1, asked)
    }

    @Test
    fun aTallRowHasEqualSpaceAboveAndBelowItsWords() {
        val long = "Quarterly review of the northern region's supply chain, with the appendix on freight costs"
        show { DocumentRow(long, DocumentState.Ready("Markdown · 6 passages", removal), Modifier.testTag("row")) }
        val row = rule.onNodeWithTag("row").getBoundsInRoot()
        val title = rule.onNodeWithText(long, useUnmergedTree = true).getBoundsInRoot()
        val detail = rule.onNodeWithText("Markdown · 6 passages", useUnmergedTree = true).getBoundsInRoot()
        assertEquals(title.top.value - row.top.value, row.bottom.value - detail.bottom.value, 0.5f)
    }

    @Test
    fun aStalledRowFreezesItsRingAndEndsItsActionOnTheTextEdge() {
        var resumed = 0
        show {
            DocumentRow(
                "BGE Small",
                DocumentState.Stalled("Paused · 12 of 36 MB", 0.33f, TextAction("Resume") { resumed++ }),
                Modifier.testTag("row"),
            )
        }
        val info =
            rule
                .onNodeWithText("BGE Small")
                .fetchSemanticsNode()
                .config
                .getOrNull(SemanticsProperties.ProgressBarRangeInfo)
        assertEquals(0.33f, info?.current)
        rule.onNodeWithContentDescription("Stop adding BGE Small").assertDoesNotExist()
        rule.onNodeWithText("Resume").performClick()
        assertEquals(1, resumed)
        val row = rule.onNodeWithTag("row").getBoundsInRoot()
        val words = rule.onNodeWithText("Resume", useUnmergedTree = true).getBoundsInRoot()
        assertEquals(DemoSpacing.textEdge.value, row.right.value - words.right.value, 0.5f)
    }

    @Test
    fun aShortLinkEndsItsLabelOnTheTextEdgeNotInsideItsTarget() {
        show {
            ListRow(
                "Scan",
                subtitle = "Failed",
                end = { RowAction(TextAction("OK") {}) },
                modifier = Modifier.testTag("row"),
            )
        }
        val row = rule.onNodeWithTag("row").getBoundsInRoot()
        val words = rule.onNodeWithText("OK", useUnmergedTree = true).getBoundsInRoot()
        assertEquals(DemoSpacing.textEdge.value, row.right.value - words.right.value, 0.5f)
    }

    @Test
    fun anAddingRowAnnouncesItsProgress() {
        show { DocumentRow("Meeting", DocumentState.Adding("Indexing · 16 of 40 passages", 0.4f, onCancel = {})) }
        val info =
            rule
                .onNodeWithText(
                    "Meeting",
                ).fetchSemanticsNode()
                .config
                .getOrNull(SemanticsProperties.ProgressBarRangeInfo)
        assertEquals(0.4f, info?.current)
    }

    @Test
    fun pastTwoLinesTheGlyphAndTheButtonStayByTheFirstLine() {
        val long = "Quarterly review of the northern region's supply chain, with the appendix on freight costs"
        show { DocumentRow(long, DocumentState.Ready("PDF · 12 pages", removal)) }
        val button = rule.onNodeWithContentDescription("Remove $long").getBoundsInRoot()
        val title = rule.onNodeWithText(long, useUnmergedTree = true).getBoundsInRoot()
        // the button's centre is on the title's first line (a line is 24 dp), not on the middle of the block
        assertEquals(title.top.value + 12f, (button.top + button.bottom).value / 2, 0.5f)
    }

    @Test
    fun theWordsAreOneNodeAndTheButtonIsAnother() {
        show { DocumentRow("Fern care guide", states().first().second) }
        // the title and its line read together: one node holds both, and the button is not part of it
        rule.onNodeWithText("Fern care guide").assertExists()
        val merged = rule.onNodeWithText("Fern care guide").fetchSemanticsNode()
        val texts =
            merged.config
                .getOrNull(SemanticsProperties.Text)
                .orEmpty()
                .map { it.text }
        assertEquals(listOf("Fern care guide", "Markdown · 6 passages"), texts)
        assertTrue(
            merged.config.getOrNull(SemanticsProperties.ContentDescription) == null,
        )
    }

    @Test
    fun everyButtonIsATargetOfFortyEightDp() {
        show { Column { states().forEach { (title, state) -> DocumentRow(title, state) } } }
        val buttons = rule.onAllNodes(hasClickAction()).fetchSemanticsNodes()
        assertEquals(states().size, buttons.size)
        for (button in buttons) {
            // the test device is 2x, so 48 dp is 96 px both ways
            assertEquals(48f * 2, button.boundsInRoot.width)
            assertEquals(48f * 2, button.boundsInRoot.height)
        }
    }

    @Test
    fun aLongNameWrapsToThreeLinesAndKeepsTheButtonWhole() = longName(1f)

    @Test
    fun atTwiceTheFontALongNameStillWrapsToThreeLinesAndTheButtonStaysReachable() = longName(2f)

    private fun longName(scale: Float) {
        val long = "Quarterly review of the northern region's supply chain, with the appendix on freight costs"
        show(fontScale = scale) { DocumentRow(long, states(long).first().second) }
        val title = rule.onNodeWithText(long, useUnmergedTree = true).layout()
        assertTrue("lines at $scale", title.lineCount <= 3)
        val button = rule.onNodeWithContentDescription("Remove $long").getBoundsInRoot()
        val text = rule.onNodeWithText(long, useUnmergedTree = true).getBoundsInRoot()
        assertTrue("the words stop before the button at $scale", text.right <= button.left)
        assertTrue("the button stays inside the card at $scale", button.right <= 360.dp)
        assertEquals(DemoSize.target, button.height)
    }

    @Test
    fun atTwiceTheFontNeitherTheLeadNorTheReasonIsCutBeforeThreeLines() {
        show(
            fontScale = 2f,
        ) { DocumentRow("Scan 0412.pdf", DocumentState.Failed("Couldn't add.", "It has no text.", onDismiss = {})) }
        val detail = rule.onNodeWithText("Couldn't add. It has no text.", useUnmergedTree = true).layout()
        assertFalse(detail.hasVisualOverflow)
        assertTrue(detail.lineCount <= 3)
    }

    @Test
    fun aFailedLinesLeadIsTheOnlyPartInTheDangerInkInLight() = leadIsDanger(ThemeMode.Light, LightDemoColors.danger)

    @Test
    fun aFailedLinesLeadIsTheOnlyPartInTheDangerInkInDark() = leadIsDanger(ThemeMode.Dark, DarkDemoColors.danger)

    private fun leadIsDanger(mode: ThemeMode, danger: Color) {
        show(
            mode,
        ) { DocumentRow("Scan 0412.pdf", DocumentState.Failed("Couldn't add.", "It has no text.", onDismiss = {})) }
        val spans =
            rule
                .onNodeWithText("Couldn't add. It has no text.", useUnmergedTree = true)
                .layout()
                .layoutInput.text.spanStyles
        assertEquals(1, spans.size)
        assertEquals(danger, spans.single().item.color)
        assertEquals("Couldn't add.".length, spans.single().end)
    }

    @Test
    fun rightToLeftPutsTheButtonOnTheLeftAndTheGlyphsDoNotMirror() {
        show(direction = LayoutDirection.Rtl) { DocumentRow("Fern care guide", states().first().second) }
        val button = rule.onNodeWithContentDescription("Remove Fern care guide").getBoundsInRoot()
        val text = rule.onNodeWithText("Fern care guide", useUnmergedTree = true).getBoundsInRoot()
        assertTrue("the button leads at the start", button.right <= text.left)
        // neither glyph points a way, so neither is flipped (Material keeps them out of its auto-mirrored set)
        assertFalse(DemoIcons.Document.autoMirror)
        assertFalse(DemoIcons.Delete.autoMirror)
    }

    @Test
    fun removalAsksInPlaceOnTheTextsLineAndAnswersBothWays() {
        show { DocumentRow("Fern care guide", DocumentState.Ready("Markdown · 6 passages", removal, asking = true)) }
        rule.onNodeWithText("Fern care guide").assertDoesNotExist()
        val question = rule.onNodeWithText("Remove Fern care guide?").getBoundsInRoot()
        assertEquals(DemoSpacing.textStart, question.left)
        // a tap sooner could be the second of a double tap, and is ignored
        rule.mainClock.advanceTimeBy(PAST_A_DOUBLE_TAP)
        rule.onNodeWithText("Remove").performClick()
        rule.onNodeWithText("Cancel").performClick()
        assertEquals(1, removed)
        assertEquals(1, cancelled)
    }

    @Test
    fun atTwiceTheFontTheQuestionsButtonsStackAndNoLabelIsBroken() {
        show(fontScale = 2f) {
            DocumentRow("Fern care guide", DocumentState.Ready("Markdown · 6 passages", removal, asking = true))
        }
        val remove = rule.onNodeWithText("Remove", useUnmergedTree = true)
        assertEquals(1, remove.layout().lineCount)
        val cancel = rule.onNodeWithText("Cancel", useUnmergedTree = true)
        assertEquals(1, cancel.layout().lineCount)
        assertTrue(cancel.getBoundsInRoot().top >= remove.getBoundsInRoot().bottom)
    }

    @Test
    fun atLargeFontARowsTextActionStartsOnTheWordsLine() {
        show(fontScale = 2f) {
            ListRow("BGE Small", subtitle = "On this phone", leading = DemoIcons.Embeddings, end = {
                RowAction(TextAction("Remove") {})
            })
        }
        val title = rule.onNodeWithText("BGE Small", useUnmergedTree = true).getBoundsInRoot()
        val action = rule.onNodeWithText("Remove", useUnmergedTree = true).getBoundsInRoot()
        assertEquals(DemoSpacing.textStart, title.left)
        assertEquals("the words of the action start on the line", title.left, action.left)
        assertTrue("under the words", action.top >= title.bottom)
        val target = rule.onNode(hasClickAction()).getBoundsInRoot()
        assertEquals(DemoSize.target, target.height)
    }

    @Test
    fun aListRowsGlyphStaysByTheFirstLinePastTwoLines() {
        val long = "Quarterly review of the northern region's supply chain, with the appendix on freight costs"
        show { ListRow(long, subtitle = "PDF", leading = DemoIcons.Document, modifier = Modifier.testTag("row")) }
        val file = File("build/measure/list-row-glyph.png")
        rule.onNodeWithTag("row").captureRoboImage(file.path, RoborazziOptions(taskType = RoborazziTaskType.Record))
        val image = ImageIO.read(file)
        val surface = LightDemoColors.surface.toArgb()
        // the document glyph's drawing, in the leading column: its top is the first line's, a few dp under the line's
        var top = -1
        for (y in 0 until image.height) {
            if ((16 * 2 until 40 * 2).any { x -> differs(image.getRGB(x, y), surface) }) {
                top = y
                break
            }
        }
        val firstLineTop =
            rule
                .onNodeWithText(long, useUnmergedTree = true)
                .getBoundsInRoot()
                .top.value * 2
        assertTrue(
            "glyph ink at $top px, first line at $firstLineTop px",
            top >= firstLineTop && top < firstLineTop + 12,
        )
    }

    @Test
    fun aTextActionAndEveryIconButtonEndWhereTheirDrawingsEndOnTheSameLine() {
        // the Remove link of a list row, and the delete, the stop and the dismiss glyphs of document rows, in one
        // card: the rightmost drawn pixel of each is the same distance from the card's edge
        val all = states()
        show {
            GroupedList(Modifier.testTag("card"), DividerInset.Text) {
                row { ListRow("BGE Small", end = { RowAction(TextAction("Remove") {}) }) }
                for ((title, state) in all) row { DocumentRow(title, state) }
            }
        }
        val file = File("build/measure/trailing-edge.png")
        rule.onNodeWithTag("card").captureRoboImage(file.path, RoborazziOptions(taskType = RoborazziTaskType.Record))
        val image = ImageIO.read(file)
        // the card is drawn in the surface token, so a pixel that differs from it is ink
        val surface = LightDemoColors.surface.toArgb()
        val controls =
            rule
                .onAllNodes(hasClickAction())
                .fetchSemanticsNodes()
                .map { it.boundsInRoot }
                .filter { it.width > 0f }
        assertEquals("every row has one trailing control", all.size + 1, controls.size)
        val edges =
            controls.map { box ->
                var right = -1
                for (x in box.left.toInt() until image.width) {
                    for (y in box.top.toInt() until box.bottom.toInt()) {
                        if (differs(image.getRGB(x, y), surface)) right = x
                    }
                }
                image.width - 1 - right
            }
        assertTrue("drawn ${edges.map { it / 2f }} dp from the edge", edges.all { abs(it - edges.first()) <= 1 })
    }

    @Test
    fun valuesAndIconsInRowsEndWhereATextActionsWordsDo() {
        val rows: List<@Composable () -> Unit> =
            listOf(
                { ListRow("Throttling", end = { RowValue("Light") }) },
                { ListRow("Key", control = { RowCopyAction("Copy key", {}) }) },
                { ListRow("Advanced", onClick = {}, control = { RowFoldMark(open = true) }) },
                { ListRow("Docked view", onClick = {}, chevron = true) },
                { ListRow("BGE Small", end = { RowAction(TextAction("Remove") {}) }) },
            )
        show { Column { rows.forEachIndexed { i, row -> GroupedList(Modifier.testTag("row$i")) { row { row() } } } } }
        val surface = LightDemoColors.surface.toArgb()
        val edges =
            rows.indices.map { i ->
                val file = File("build/measure/row-edge-$i.png")
                val record = RoborazziOptions(taskType = RoborazziTaskType.Record)
                rule.onNodeWithTag("row$i").captureRoboImage(file.path, record)
                val image = ImageIO.read(file)
                // the middle of the row, clear of the card's corners
                val lines = image.height / 4 until image.height * 3 / 4
                val right =
                    (0 until image.width)
                        .last { x -> lines.any { y -> differs(image.getRGB(x, y), surface) } }
                (image.width - 1 - right) / 2f
            }
        assertTrue("drawn $edges dp from the edge", edges.all { abs(it - DemoSpacing.textEdge.value) <= 1f })
    }

    private fun differs(pixel: Int, surface: Int): Boolean =
        (0..2).sumOf { abs(((pixel shr (it * 8)) and 0xFF) - ((surface shr (it * 8)) and 0xFF)) } > INK

    @Test
    fun aTextDividerIsDrawnWhereTheTitlesStartAndAnEdgeOneAtTheRowsInset() {
        val state = DocumentState.Ready("Markdown · 6 passages", removal)
        show {
            Column {
                GroupedList(Modifier.testTag("text"), DividerInset.Text) {
                    row { DocumentRow("Fern", state) }
                    row { DocumentRow("Lease", state) }
                }
                GroupedList(Modifier.testTag("edge"), DividerInset.Edge) {
                    row { DocumentRow("Moss", state) }
                    row { DocumentRow("Ferns", state) }
                }
            }
        }
        val title = rule.onNodeWithText("Fern", useUnmergedTree = true).getBoundsInRoot()
        val textDivider = rule.onNode(hasTestTag(DsTags.GROUP_DIVIDER) and hasAnyAncestor(hasTestTag("text")))
        assertEquals(title.left, textDivider.getBoundsInRoot().left)
        assertEquals(DemoSpacing.textStart, textDivider.getBoundsInRoot().left)
        val edgeDivider = rule.onNode(hasTestTag(DsTags.GROUP_DIVIDER) and hasAnyAncestor(hasTestTag("edge")))
        assertEquals(DemoSpacing.item, edgeDivider.getBoundsInRoot().left)
    }

    @Test
    fun theBarShowsWhatBlocksItAndItsButtonDoesNothingWhileBlocked() {
        var clicks = 0
        show { PageActionBar("Add a document", { clicks++ }, blockedBy = "You can add documents soon.") }
        rule.onNodeWithText("You can add documents soon.").assertExists()
        rule.onNodeWithText("Add a document").performClick()
        assertEquals(0, clicks)
        rule.onNodeWithText("Add a document").assertIsNotEnabled()
    }

    @Test
    fun theBarWithNothingInItsWayIsJustTheEnabledButton() {
        var clicks = 0
        show { PageActionBar("Add a document", { clicks++ }) }
        rule.onNodeWithText("Add a document").performClick()
        assertEquals(1, clicks)
    }

    private companion object {
        /** How far a pixel's three channels, in 0 to 255, sum from the card's surface before it counts as drawn. */
        const val INK = 60
        const val PAST_A_DOUBLE_TAP = 500L
    }
}
