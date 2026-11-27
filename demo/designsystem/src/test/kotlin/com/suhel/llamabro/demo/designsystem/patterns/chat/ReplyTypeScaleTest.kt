package com.suhel.llamabro.demo.designsystem.patterns.chat

import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.suhel.llamabro.demo.designsystem.foundation.DemoSpacing
import com.suhel.llamabro.demo.designsystem.foundation.DemoTheme
import com.suhel.llamabro.demo.designsystem.foundation.DemoType
import com.suhel.llamabro.demo.designsystem.foundation.LightDemoColors
import com.suhel.llamabro.demo.designsystem.foundation.ThemeMode
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** D181: a reply's markdown on GitHub's type scale, its headings, their rules and gaps, and its table's zebra rows. */
@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "w411dp-h891dp")
class ReplyTypeScaleTest {
    @get:Rule
    val rule = createComposeRule()

    private fun heading(level: Int) = MarkdownBlock.Heading(level, listOf(MarkdownSpan("H$level")))

    private fun paragraph(text: String) = MarkdownBlock.Paragraph(listOf(MarkdownSpan(text)))

    private fun show(vararg blocks: MarkdownBlock, page: Boolean = false) =
        rule.setContent {
            DemoTheme(ThemeMode.Light) { MarkdownText(MarkdownBlocks(blocks.toList()), onCopyCode = {}, page = page) }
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

    @Test
    fun eachHeadingLevelTakesItsSizeAndWeightAndOnlyTheSixthIsMuted() {
        show(*(1..6).map(::heading).toTypedArray())
        val roles = listOf(DemoType.replyH1, DemoType.replyH2, DemoType.replyH3, DemoType.replyH4)
        val all = roles + listOf(DemoType.replyH5, DemoType.replyH6)
        for ((index, role) in all.withIndex()) {
            val level = index + 1
            val style =
                rule
                    .onNodeWithText("H$level")
                    .layout()
                    .layoutInput.style
            assertEquals("H$level size", role.fontSize, style.fontSize)
            assertEquals("H$level weight", role.fontWeight, style.fontWeight)
            val ink = if (level == 6) LightDemoColors.muted else LightDemoColors.ink
            assertEquals("H$level colour", ink, style.color)
        }
    }

    @Test
    fun onlyTheFirstTwoLevelsHaveARuleUnderThem() {
        show(heading(1), heading(2), heading(3), heading(4))
        rule.onAllNodesWithTag(HEADING_RULE).assertCountEquals(2)
    }

    @Test
    fun aHeadingHasASectionAboveItAndAnItemGapBelow() {
        show(paragraph("Before"), heading(3), paragraph("After"))
        val before = rule.onNodeWithText("Before").getBoundsInRoot()
        val title = rule.onNodeWithText("H3").getBoundsInRoot()
        val after = rule.onNodeWithText("After").getBoundsInRoot()
        assertEquals(DemoSpacing.section, title.top - before.bottom)
        assertEquals(DemoSpacing.item, after.top - title.bottom)
    }

    @Test
    fun aRuleHasASectionMarginEachSide() {
        show(paragraph("Before"), MarkdownBlock.Rule, paragraph("After"))
        val before = rule.onNodeWithText("Before").getBoundsInRoot()
        val after = rule.onNodeWithText("After").getBoundsInRoot()
        // the rule is DemoSize.track thick, so the paragraphs are two sections and a track apart
        assertEquals(DemoSpacing.section * 2 + 4.dp, after.top - before.bottom)
    }

    @Test
    fun aPagesHeadingsKeepTheirQuietSpacingAndHaveNoRule() {
        show(paragraph("Before"), heading(1), paragraph("After"), page = true)
        rule.onAllNodesWithTag(HEADING_RULE).assertCountEquals(0)
        val before = rule.onNodeWithText("Before").getBoundsInRoot()
        val title = rule.onNodeWithText("H1").getBoundsInRoot()
        assertEquals(DemoSpacing.item, title.top - before.bottom)
    }

    @Test
    fun everySecondBodyRowOfATableIsZebraStriped() {
        val cell = { text: String -> listOf(MarkdownSpan(text)) }
        show(
            MarkdownBlock.Table(
                alignments = listOf(MarkdownAlignment.Start, MarkdownAlignment.Start),
                header = listOf(cell("Call"), cell("Cost")),
                rows = (1..4).map { listOf(cell("row$it"), cell("cost$it")) },
            ),
        )
        // rows 2 and 4, two cells each
        rule.onAllNodesWithTag(ZEBRA_ROW).assertCountEquals(4)
        rule.onNodeWithText("Call").layout().layoutInput.style.let {
            assertEquals(DemoType.tableHeader.fontWeight, it.fontWeight)
        }
    }

    @Test
    fun inlineCodeIsSetSmallerInTheMonospace() {
        show(MarkdownBlock.Paragraph(listOf(MarkdownSpan("Use "), MarkdownSpan("asReversed()", code = true))))
        val text =
            rule
                .onNodeWithText("Use", substring = true)
                .layout()
                .layoutInput.text
        val style = text.spanStyles.single { it.item.fontFamily != null }.item
        assertEquals(DemoType.replyInlineCode.fontSize, style.fontSize)
        assertEquals(DemoType.replyInlineCode.fontFamily, style.fontFamily)
    }
}
