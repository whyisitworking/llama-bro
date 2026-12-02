package com.suhel.llamabro.demo.ui.chat

import com.suhel.llamabro.demo.audio.blocks
import com.suhel.llamabro.demo.designsystem.patterns.chat.MarkdownAlignment
import com.suhel.llamabro.demo.designsystem.patterns.chat.MarkdownBlock
import com.suhel.llamabro.demo.designsystem.patterns.chat.MarkdownSpan
import com.suhel.llamabro.demo.models.HubLinks
import org.commonmark.ext.footnotes.FootnoteDefinition
import org.commonmark.ext.footnotes.FootnoteReference
import org.commonmark.ext.gfm.strikethrough.Strikethrough
import org.commonmark.ext.gfm.tables.TableBlock
import org.commonmark.ext.gfm.tables.TableCell
import org.commonmark.ext.gfm.tables.TableRow
import org.commonmark.ext.task.list.items.TaskListItemMarker
import org.commonmark.node.BlockQuote
import org.commonmark.node.Code
import org.commonmark.node.Emphasis
import org.commonmark.node.FencedCodeBlock
import org.commonmark.node.HardLineBreak
import org.commonmark.node.Heading
import org.commonmark.node.HtmlBlock
import org.commonmark.node.HtmlInline
import org.commonmark.node.IndentedCodeBlock
import org.commonmark.node.Link
import org.commonmark.node.LinkReferenceDefinition
import org.commonmark.node.Node
import org.commonmark.node.OrderedList
import org.commonmark.node.Paragraph
import org.commonmark.node.SoftLineBreak
import org.commonmark.node.StrongEmphasis
import org.commonmark.node.Text
import org.commonmark.node.ThematicBreak
import com.suhel.llamabro.demo.designsystem.patterns.chat.MarkdownBlock.ListItem as ListEntry
import org.commonmark.node.ListBlock as CmList
import org.commonmark.node.ListItem as CmListItem

/**
 * Maps commonmark's tree into the design system's blocks: a reply's HTML as typed, a [page]'s flattened to text. A page
 * from [pageRepo] keeps its relative links, resolved into that repo. [notes] are the text's footnotes.
 */
internal class MarkdownTree(
    private val page: Boolean,
    private val pageRepo: String? = null,
    private val notes: Footnotes = Footnotes.None,
) {
    companion object {
        val Page = MarkdownTree(page = true)

        /** Link targets a tap may open: the web and mail. Others (intent:, tel:, file:, deep links) stay text. */
        private val safeSchemes = setOf("http", "https", "mailto")

        fun hasDefinition(node: Node): Boolean =
            node is LinkReferenceDefinition || node is FootnoteDefinition || kids(node).any(::hasDefinition)

        /** [node] and what is under it, in the text's order, but for any that isn't to be [entered]. */
        fun all(node: Node, entered: (Node) -> Boolean = { true }): Sequence<Node> =
            if (entered(node)) sequenceOf(node) + kids(node).flatMap { all(it, entered) } else emptySequence()

        private fun kids(node: Node): Sequence<Node> = generateSequence(node.firstChild) { it.next }
    }

    /** The design system's blocks for one parsed block: none, one, or a list's items. */
    fun blocks(node: Node): List<MarkdownBlock> =
        when (node) {
            is Paragraph -> {
                listOf(MarkdownBlock.Paragraph(spans(node)))
            }

            is Heading -> {
                listOf(MarkdownBlock.Heading(node.level, spans(node)))
            }

            is FencedCodeBlock -> {
                listOf(MarkdownBlock.Code(language(node.info), node.literal.removeSuffix("\n")))
            }

            is IndentedCodeBlock -> {
                listOf(MarkdownBlock.Code(null, node.literal.removeSuffix("\n")))
            }

            is CmList -> {
                items(node)
            }

            // a quote that holds only a link reference definition shows nothing
            is BlockQuote -> {
                children(node).let { if (it.isEmpty()) emptyList() else listOf(MarkdownBlock.Quote(it)) }
            }

            is ThematicBreak -> {
                listOf(MarkdownBlock.Rule)
            }

            is TableBlock -> {
                listOf(table(node))
            }

            is HtmlBlock -> {
                html(node)
            }

            // a footnote is drawn at the end ([footnotes])
            is LinkReferenceDefinition, is FootnoteDefinition -> {
                emptyList()
            }

            else -> {
                children(node)
            }
        }

    fun children(node: Node): List<MarkdownBlock> = kids(node).flatMap(::blocks).toList()

    /** The footnotes the text names, for its end; null when there are none. */
    fun footnotes(): MarkdownBlock.Footnotes? =
        notes.named.takeIf { it.isNotEmpty() }?.let { named -> MarkdownBlock.Footnotes(named.map(::children)) }

    /** A heading's words as it would show them, without their styles. */
    fun plainText(node: Heading): String = spans(node).joinToString("") { it.text }

    /** A reply's HTML shows as typed (the app draws no HTML); a page's is its text, a paragraph per HTML paragraph. */
    private fun html(node: HtmlBlock): List<MarkdownBlock> =
        if (page) {
            PageHtml.paragraphs(node.literal).map { MarkdownBlock.Paragraph(listOf(MarkdownSpan(it))) }
        } else {
            listOf(MarkdownBlock.Paragraph(listOf(MarkdownSpan(node.literal.trimEnd('\n')))))
        }

    /** The first word of a fence's info string, as GFM reads it: "kotlin" of "kotlin title=x". */
    private fun language(info: String?): String? =
        info
            ?.trim()
            ?.substringBefore(' ')
            ?.ifEmpty { null }

    /** A list's items, numbered from its start: each one's first paragraph beside its marker, the rest under it. */
    private fun items(list: CmList): List<ListEntry> {
        val ordered = list is OrderedList
        val start = (list as? OrderedList)?.markerStartNumber ?: 1
        return kids(list)
            .filterIsInstance<CmListItem>()
            .mapIndexed { k, item ->
                val content = children(item)
                val first = content.firstOrNull() as? MarkdownBlock.Paragraph
                ListEntry(
                    ordered = ordered,
                    index = if (ordered) start + k else 0,
                    spans = first?.spans.orEmpty(),
                    blocks = if (first != null) content.drop(1) else content,
                    startsList = k == 0,
                    checked = (item.firstChild as? TaskListItemMarker)?.isChecked,
                )
            }.toList()
    }

    private fun table(table: TableBlock): MarkdownBlock.Table {
        // the head's row, then the body's
        val rows =
            kids(table)
                .flatMap(::kids)
                .filterIsInstance<TableRow>()
                .map { kids(it).filterIsInstance<TableCell>().toList() }
                .toList()
        val header = rows.firstOrNull().orEmpty()
        val width = header.size
        val alignments =
            header.map {
                when (it.alignment) {
                    TableCell.Alignment.CENTER -> MarkdownAlignment.Center
                    TableCell.Alignment.RIGHT -> MarkdownAlignment.End
                    else -> MarkdownAlignment.Start
                }
            }
        // a body row is as wide as the header: short rows are filled with empty cells, long ones cut
        val body = rows.drop(1).map { row -> List(width) { row.getOrNull(it)?.let(::spans).orEmpty() } }
        return MarkdownBlock.Table(alignments, header.map(::spans), body)
    }

    /** The inline marks in force while a node's text is read. */
    private data class Marks(
        val bold: Boolean = false,
        val italic: Boolean = false,
        val strike: Boolean = false,
        val link: String? = null,
    )

    /** The inline text of a paragraph, heading or cell as spans, neighbours with the same marks joined. */
    private fun spans(node: Node): List<MarkdownSpan> {
        val out = ArrayList<MarkdownSpan>()
        inline(node, Marks(), out)
        return out.ifEmpty { listOf(MarkdownSpan("")) }
    }

    private fun inline(parent: Node, marks: Marks, out: MutableList<MarkdownSpan>) {
        var node = parent.firstChild
        while (node != null) {
            when (node) {
                is Text -> {
                    add(out, node.literal, marks, code = false)
                }

                is Code -> {
                    add(out, node.literal, marks, code = true)
                }

                is SoftLineBreak, is HardLineBreak -> {
                    add(out, if (node is SoftLineBreak) " " else "\n", marks, code = false)
                }

                // a reply's shows as typed (the app renders no HTML); a page's tags go, a line break stays one
                is HtmlInline -> {
                    add(
                        out,
                        if (page) PageHtml.inline(node.literal) else node.literal,
                        marks,
                        code = false,
                    )
                }

                is Emphasis -> {
                    inline(node, marks.copy(italic = true), out)
                }

                is StrongEmphasis -> {
                    inline(node, marks.copy(bold = true), out)
                }

                is Strikethrough -> {
                    inline(node, marks.copy(strike = true), out)
                }

                is Link -> {
                    inline(node, marks.copy(link = target(node.destination)), out)
                }

                is FootnoteReference -> {
                    footnote(node, marks, out)
                }

                // an image shows its alt text, the image's children, plainly
                else -> {
                    inline(node, marks, out)
                }
            }
            node = node.next
        }
    }

    /**
     * A footnote's number, or its brackets as typed when the text has no such note. A comma parts two numbers side by
     * side, which would read as one ("12"); a space, also in what is read aloud or copied, parts a number from the word
     * or the year before it.
     */
    private fun footnote(node: FootnoteReference, marks: Marks, out: MutableList<MarkdownSpan>) {
        val number = notes.number(node.label)
        if (number == null) {
            add(out, "[^${node.label}]", marks, code = false)
        } else {
            val before = if (out.lastOrNull()?.raised == true) ",\u00A0" else "\u200A"
            out += MarkdownSpan("$before$number", raised = true)
        }
    }

    private fun safe(url: String): Boolean = url.substringBefore(':', "").lowercase() in safeSchemes

    /** Where a link goes: a safe one as written, else on a model's page a relative one resolved into its repo. */
    private fun target(destination: String): String? =
        destination.takeIf(::safe) ?: pageRepo?.let { HubLinks.absolute(destination, it) }

    private fun add(out: MutableList<MarkdownSpan>, text: String, marks: Marks, code: Boolean) {
        if (text.isEmpty()) return
        val span = MarkdownSpan(text, marks.bold, marks.italic, code, marks.link, marks.strike)
        val last = out.lastOrNull()
        if (last != null && last.copy(text = "") == span.copy(text = "")) {
            out[out.lastIndex] = last.copy(text = last.text + text)
        } else {
            out += span
        }
    }
}
