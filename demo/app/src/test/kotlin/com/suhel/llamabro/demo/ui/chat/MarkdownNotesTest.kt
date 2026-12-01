package com.suhel.llamabro.demo.ui.chat

import com.suhel.llamabro.demo.designsystem.patterns.chat.MarkdownBlock
import com.suhel.llamabro.demo.designsystem.patterns.chat.MarkdownSpan
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Task lists and footnotes, whole and as a reply streams in. */
class MarkdownNotesTest {
    private fun blocks(text: String) = Markdown.parse(text).blocks

    private fun words(block: MarkdownBlock) = (block as MarkdownBlock.Paragraph).spans.joinToString("") { it.text }

    private fun notes(text: String) = blocks(text).filterIsInstance<MarkdownBlock.Footnotes>()

    @Test fun aTaskHasItsBoxAndAnyOtherItemHasNone() {
        val items = blocks("- [x] Pack\n- [ ] Book a train\n  - [X] Nested\n- Plain\n1. [ ] Numbered")
        val tasks = items.filterIsInstance<MarkdownBlock.ListItem>()
        assertEquals(listOf(true, false, null, false), tasks.map { it.checked })
        assertEquals(listOf("Pack", "Book a train", "Plain", "Numbered"), tasks.map { it.spans.single().text })
        assertEquals(true, (tasks[1].blocks.single() as MarkdownBlock.ListItem).checked)
        assertEquals("a box is only an item's", "[x] not a task", words(blocks("[x] not a task").single()))
    }

    @Test fun footnotesAreNumberedAsTheTextNamesThemAndDrawnOnceAtItsEnd() {
        val text =
            "One[^b] two[^A] again[^b].\n\n[^a]: First **note**.\n" +
                "[^b]: Second note.\n[^c]: Never named.\n\nAfter."
        val all = blocks(text)
        assertEquals(3, all.size)
        val named =
            (all[0] as MarkdownBlock.Paragraph).spans.filter { it.raised }.map {
                it.text.trim(
                    '\u200A',
                    ',',
                    '\u00A0',
                )
            }
        assertEquals("by first naming, whatever the case", listOf("1", "2", "1"), named)
        assertEquals("After.", words(all[1]))
        val notes = (all[2] as MarkdownBlock.Footnotes).notes
        assertEquals(listOf("Second note.", "First note."), notes.map { words(it.single()) })
    }

    @Test fun twoNumbersSideBySideHaveACommaAndOneAfterAYearASpace() {
        val spans = (blocks("In 2020[^1][^2].\n\n[^1]: a\n[^2]: b").first() as MarkdownBlock.Paragraph).spans
        assertEquals(listOf("\u200A1", ",\u00A02"), spans.filter { it.raised }.map(MarkdownSpan::text))
        assertEquals("In 2020\u200A1,\u00A02.", spans.joinToString("") { it.text })
    }

    @Test fun aNoteNamedInAnotherComesAfterThoseInTheTextAndARingOfThemEnds() {
        val notes = notes("One[^a] two[^b].\n\n[^a]: See[^c].\n[^b]: Two.\n[^c]: Back to[^a].").single().notes
        assertEquals(3, notes.size)
        assertEquals("See\u200A3.", words(notes[0].single()))
        assertEquals("Back to\u200A1.", words(notes[2].single()))
    }

    @Test fun aNumberWithNoNoteStaysAsTyped() {
        assertEquals("Not yet[^1].", words(blocks("Not yet[^1].").single()))
        assertTrue(notes("[^1]: Never named.").isEmpty())
    }

    @Test fun aReplyThatStreamsInReadsAsItDoesWholeAtEveryCharacter() {
        val replies =
            listOf(
                "Intro[^1] and[^late].\n\n- [x] done\n- [ ] to do[^1]\n\n```kotlin\nval a = 1\n```\n\n" +
                    "| a | b |\n|--|--|\n| 1[^1] | 2 |\n\n> quoted[^late]\n\n[^1]: The first.\n\n    More of it.\n\n" +
                    "Between.\n\n[^late]: Comes last, see[^1].\n\n# After\n\nText[^1].",
                "- [ ] one\n- [x] two\n\n  under it\n  - [ ] three\n- [",
                "See [this] and[^n].\n\n[this]: https://example.com\n[^n]: Note.",
            )
        for (reply in replies) {
            var parsed: Markdown.Parsed? = null
            for (end in 1..reply.length) {
                val text = reply.substring(0, end)
                parsed = Markdown.parseKeeping(text, parsed)
                // a last line that may be an underline is held back while streaming
                assertEquals(text, Markdown.parse(parsed.text), parsed.blocks)
            }
            assertEquals(Markdown.parse(reply), parsed!!.blocks)
        }
    }
}
