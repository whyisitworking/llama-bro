package com.suhel.llamabro.demo.designsystem.patterns.chat

import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.text.AnnotatedString
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.suhel.llamabro.demo.designsystem.foundation.DemoTheme
import com.suhel.llamabro.demo.designsystem.foundation.ThemeMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** Inline code sits between hair spaces for the eye; what a screen reader gets is the text without them. */
@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "w411dp-h891dp")
class InlineCodeSemanticsTest {
    @get:Rule
    val rule = createComposeRule()

    private fun show(vararg spans: MarkdownSpan) =
        rule.setContent {
            DemoTheme(ThemeMode.Light) {
                MarkdownText(MarkdownBlocks(listOf(MarkdownBlock.Paragraph(spans.toList()))), onCopyCode = {})
            }
        }

    private fun text(content: String): AnnotatedString =
        rule
            .onNodeWithText(content)
            .fetchSemanticsNode()
            .config[SemanticsProperties.Text]
            .single()

    @Test
    fun theSemanticsTextHasNoHairSpaces() {
        show(MarkdownSpan("Run "), MarkdownSpan("ls -la", code = true), MarkdownSpan(" now"))
        val read = text("Run ls -la now")
        assertFalse("no U+200A", read.text.contains(' '))
        assertEquals("Run ls -la now", read.text)
    }

    @Test
    fun aLinkNextToCodeKeepsItsRangeInTheReadText() {
        show(
            MarkdownSpan("see "),
            MarkdownSpan("x", code = true),
            MarkdownSpan(" and "),
            MarkdownSpan("docs", link = "https://a.b"),
        )
        val read = text("see x and docs")
        val links = read.getLinkAnnotations(0, read.length)
        assertEquals(1, links.size)
        assertEquals("docs", read.text.substring(links.single().start, links.single().end))
    }
}
