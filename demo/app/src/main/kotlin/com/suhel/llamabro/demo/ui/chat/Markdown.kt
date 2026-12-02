package com.suhel.llamabro.demo.ui.chat

import androidx.tracing.trace
import com.suhel.llamabro.demo.audio.blocks
import com.suhel.llamabro.demo.chat.key
import com.suhel.llamabro.demo.designsystem.patterns.chat.MarkdownBlock
import com.suhel.llamabro.demo.designsystem.patterns.chat.MarkdownBlocks
import com.suhel.llamabro.demo.models.HubLinks
import com.suhel.llamabro.demo.models.Names
import org.commonmark.ext.autolink.AutolinkExtension
import org.commonmark.ext.footnotes.FootnoteDefinition
import org.commonmark.ext.footnotes.FootnoteReference
import org.commonmark.ext.footnotes.FootnotesExtension
import org.commonmark.ext.gfm.strikethrough.StrikethroughExtension
import org.commonmark.ext.gfm.tables.TablesExtension
import org.commonmark.ext.task.list.items.TaskListItemsExtension
import org.commonmark.node.BlockQuote
import org.commonmark.node.HardLineBreak
import org.commonmark.node.Heading
import org.commonmark.node.HtmlBlock
import org.commonmark.node.HtmlInline
import org.commonmark.node.Image
import org.commonmark.node.Link
import org.commonmark.node.Node
import org.commonmark.node.Paragraph
import org.commonmark.node.SoftLineBreak
import org.commonmark.node.Text
import org.commonmark.parser.IncludeSourceSpans
import org.commonmark.parser.Parser

/**
 * A reply's markdown, parsed by commonmark-java with the GFM tables, strikethrough, bare-URL links, task lists and
 * footnotes (D74), into the design system's blocks. Images show their alt text, HTML shows as typed, and maths is left
 * as text. An open fence runs to the end as code, so a streaming reply never flashes raw backticks. A model's page
 * ([parsePage]) is read the same way, but its HTML is flattened to its text.
 */
object Markdown {
    private val parser =
        Parser
            .builder()
            .extensions(
                listOf(
                    TablesExtension.create(),
                    StrikethroughExtension.create(),
                    AutolinkExtension.create(),
                    TaskListItemsExtension.create(),
                    FootnotesExtension.create(),
                ),
            ).includeSourceSpans(IncludeSourceSpans.BLOCKS)
            .build()

    /** A line being written that is only dashes or equals signs: complete, it could underline the line above. */
    private val underline = Regex("^ {0,3}(-+|=+)[ \t]*$")

    /** Parses all of [text]. */
    fun parse(text: String): MarkdownBlocks = parse(text, null)

    /**
     * Parses a model's page (its `README.md`, models-screen design "The card"). Pages lean on HTML for centred logos,
     * badges and link rows; the app draws no HTML, so a block of it becomes its text, a paragraph per HTML paragraph,
     * and inline tags go, leaving their words. Images keep their alt text: the app has no image loader (D116). A
     * leading heading that only repeats [dropHeading] (the model's name, already the sheet's title) is left out: the
     * first heading before any text of the page's own, after the HTML logos and badges many pages open with, read as
     * [Names.key] reads a repo's name and without separators, so "# Qwen3.5-4B-GGUF" goes under "Qwen3.5 4B" (models
     * audit S5). What a page carries for GitHub rather than for a reader is left out first ([PageNoise], D123): its
     * note and warning boxes, and paragraphs or HTML blocks that are only links or badge images. Given the [pageRepo]
     * the page is from, its relative links point into that repo on Hugging Face ([HubLinks.absolute], D156); a reply's
     * stay dropped.
     */
    fun parsePage(text: String, dropHeading: String? = null, pageRepo: String? = null): MarkdownBlocks =
        trace("Markdown.parsePage") {
            val document = parser.parse(text)
            PageNoise.strip(document)
            if (dropHeading != null) {
                val first =
                    generateSequence(document.firstChild) { it.next }.firstOrNull { it !is HtmlBlock } as? Heading
                if (first != null && bare(MarkdownTree.Page.plainText(first)) == bare(dropHeading)) first.unlink()
            }
            val notes = Footnotes.of(document)
            val tree = MarkdownTree(page = true, pageRepo, notes)
            MarkdownBlocks(tree.children(document) + listOfNotNull(tree.footnotes()))
        }

    /** [name] as a model's key, without separators: "Qwen3.5-4B-GGUF" and "qwen3.5 4b" read alike. */
    private fun bare(name: String): String = Names.key(name).filter { it.isLetterOrDigit() }

    /**
     * Parses [text], the previous reply's text plus more. Only the top-level block the old text's last line may still
     * join is parsed again, with what follows it: the line being written can grow the block above it (a table's next
     * row, a list's next item, a setext underline), but nothing before that. A list or a table being written is parsed
     * again whole on each append. The blocks before it keep their instances from [previous], so they don't redraw
     * while a reply streams; those parsed again that come out equal keep theirs. While streaming, a last line of only
     * `-` or `=` waits for its end, so "Steps:" doesn't flash as a heading before "- step" is written.
     */
    fun parse(text: String, previous: Parsed?): MarkdownBlocks = parseKeeping(text, previous).blocks

    /**
     * A parse that remembers the line each block's top-level source starts on ([starts]; a list's items share their
     * list's) and where the next append parses again from ([restart]: the last top-level block that starts before the
     * text's last line). A link reference definition or a footnote reaches back to the text before it, so a reply
     * with one is parsed whole ([whole]). [text] is the text parsed, which leaves out a last line held back as a
     * possible underline. [readFrom] is where this parse began reading [text]: the work it did, which a test bounds
     * instead of a clock.
     */
    class Parsed internal constructor(
        val text: String,
        val blocks: MarkdownBlocks,
        internal val starts: IntArray,
        internal val restart: Int,
        internal val whole: Boolean,
        internal val readFrom: Int,
    )

    fun parseKeeping(text: String, previous: Parsed?): Parsed =
        trace("Markdown.parse") {
            parseKeepingUntraced(text, previous)
        }

    private fun parseKeepingUntraced(full: String, previous: Parsed?): Parsed {
        val lastLine = full.lastIndexOf('\n') + 1
        val text =
            if (previous != null && lastLine > 0 && underline.matches(full.substring(lastLine))) {
                full.substring(0, lastLine)
            } else {
                full
            }
        val from = if (previous == null || previous.whole || !text.startsWith(previous.text)) 0 else previous.restart
        // from 0 a parse never returns null: a definition there has nothing earlier to reach back to
        return parseFrom(text, from, previous) ?: checkNotNull(parseFrom(text, 0, previous))
    }

    /**
     * Parses [text] from [from], a top-level block's line start, keeping [previous]'s blocks before it; null when the
     * part read holds a link reference definition or a footnote, so earlier text must be read again with it.
     */
    private fun parseFrom(text: String, from: Int, previous: Parsed?): Parsed? {
        val document = parser.parse(if (from == 0) text else text.substring(from))
        val whole = MarkdownTree.hasDefinition(document)
        if (whole && from > 0) return null
        val out = Collector(text, previous, from)
        val tree = MarkdownTree(page = false, notes = Footnotes.of(document))
        var node = document.firstChild
        while (node != null) {
            val start = from + lineStart(node)
            for (block in tree.blocks(node)) out.add(block, start)
            node = node.next
        }
        tree.footnotes()?.let { out.add(it, text.length) }
        return out.parsed(whole, from)
    }

    /** A parse of [text]'s blocks in order: [previous]'s before [keepBefore], then those read, with their starts. */
    private class Collector(private val text: String, private val previous: Parsed?, keepBefore: Int) {
        private val blocks = ArrayList<MarkdownBlock>()
        private val starts = ArrayList<Int>()

        init {
            if (previous != null) {
                var kept = 0
                while (kept < previous.starts.size && previous.starts[kept] < keepBefore) kept++
                blocks += previous.blocks.blocks.subList(0, kept)
                for (i in 0 until kept) starts += previous.starts[i]
            }
        }

        fun add(block: MarkdownBlock, start: Int) {
            // a block that came out the same as before keeps its instance, so it doesn't redraw
            val old = previous?.blocks?.blocks?.getOrNull(blocks.size)
            blocks += if (old != null && old == block) old else block
            starts += start
        }

        fun parsed(whole: Boolean, readFrom: Int): Parsed {
            val lastLine = text.lastIndexOf('\n') + 1
            val restart = starts.lastOrNull { it < lastLine } ?: 0
            return Parsed(text, MarkdownBlocks(blocks), starts.toIntArray(), restart, whole, readFrom)
        }
    }
}

/** Where the line of a [node]'s first character starts in the text parsed. */
private fun lineStart(node: Node): Int {
    val span = node.sourceSpans.firstOrNull() ?: return 0
    return span.inputIndex - span.columnIndex
}

/**
 * The footnotes a text both names and has, in the order it first names them: their place there is their number. One
 * named only inside another's words comes after those the text names; one never named isn't shown.
 */
internal class Footnotes private constructor(val named: List<FootnoteDefinition>) {
    private val numbers = named.withIndex().associate { (index, note) -> keyOf(note.label) to index + 1 }

    fun number(label: String): Int? = numbers[keyOf(label)]

    companion object {
        val None = Footnotes(emptyList())

        fun of(document: Node): Footnotes {
            val all = MarkdownTree.all(document)
            // the first of two with one label stands, as commonmark reads a reference to it
            val notes =
                all
                    .filterIsInstance<FootnoteDefinition>()
                    .toList()
                    .reversed()
                    .associateBy { keyOf(it.label) }
            if (notes.isEmpty()) return None
            val named = LinkedHashSet<FootnoteDefinition>()
            val inText = MarkdownTree.all(document) { it !is FootnoteDefinition }
            val waiting = ArrayDeque(inText.filterIsInstance<FootnoteReference>().toList())
            while (waiting.isNotEmpty()) {
                val note = notes[keyOf(waiting.removeFirst().label)] ?: continue
                if (named.add(note)) waiting += MarkdownTree.all(note).filterIsInstance<FootnoteReference>()
            }
            return Footnotes(named.toList())
        }

        // labels match whatever their case and spacing, as a link's do
        private fun keyOf(label: String) = label.trim().lowercase().replace(Regex("\\s+"), " ")
    }
}

/** A model page's HTML as plain text: tags, comments, scripts and styles go; entities are read; paragraphs are kept. */
internal object PageHtml {
    private val dropped =
        Regex("<!--.*?-->|<(script|style)\\b.*?</\\1\\s*>", setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE))
    private val breaks =
        Regex(
            "</?(p|div|br|h[1-6]|li|ul|ol|tr|table|center|details|summary|blockquote|pre|hr)\\b[^>]*>",
            RegexOption.IGNORE_CASE,
        )
    private val tag = Regex("<[^>]*>")
    private val lineBreak = Regex("<br\\b[^>]*>", RegexOption.IGNORE_CASE)
    private val paragraph = Regex("\\n\\s*\\n")
    private val space = Regex("\\s+")
    private val entities =
        // `&amp;` last, so "&amp;lt;" reads as "&lt;", not "<"
        listOf("&lt;" to "<", "&gt;" to ">", "&quot;" to "\"", "&#39;" to "'", "&nbsp;" to " ", "&amp;" to "&")

    /** The text of a block of HTML, a paragraph per block element, blanks left out. */
    fun paragraphs(html: String): List<String> =
        decode(tag.replace(breaks.replace(dropped.replace(html, ""), "\n\n"), ""))
            .split(paragraph)
            .map { it.replace(space, " ").trim() }
            .filter { it.isNotEmpty() }

    /** An inline tag's text: a line break stays one, any other tag is nothing. */
    fun inline(html: String): String = if (lineBreak.matches(html)) "\n" else ""

    private fun decode(text: String): String = entities.fold(text) { acc, (entity, char) -> acc.replace(entity, char) }
}

/**
 * What a model's page carries for GitHub and not for a reader (D123: the less text, the better): a note
 * box ("> [!Note]" and its kin), a paragraph that is only links or badge images (a row of badges, a bare link line),
 * and a block of HTML that is only links and images (a centred logo, a badge row). Top-level blocks only: a link inside
 * a list or a sentence is the page's own.
 */
private object PageNoise {
    private val alert =
        Regex("^\\s*\\[!(note|tip|important|warning|caution)]", RegexOption.IGNORE_CASE)
    private val separators = Regex("[\\s|·•,/–—-]*")
    private val linksAndImages =
        Regex("<a\\b[^>]*>.*?</a\\s*>|<img\\b[^>]*>", setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE))
    private val linkOrImage = Regex("<(a|img)\\b", RegexOption.IGNORE_CASE)
    private val tag = Regex("<[^>]*>|&nbsp;")

    fun strip(document: Node) {
        generateSequence(document.firstChild) { it.next }.toList().filter(::isNoise).forEach(Node::unlink)
    }

    private fun isNoise(node: Node): Boolean =
        when (node) {
            is BlockQuote -> (node.firstChild as? Paragraph)?.let { alert.containsMatchIn(literal(it)) } == true
            is Paragraph -> onlyLinks(node)
            is HtmlBlock -> linkOrImage.containsMatchIn(node.literal) && onlyLinks(node.literal)
            else -> false
        }

    /** A paragraph of nothing but links and images, with at most spaces, breaks and separators between them. */
    private fun onlyLinks(paragraph: Paragraph): Boolean {
        var links = 0
        var node = paragraph.firstChild
        while (node != null) {
            when (node) {
                is Link, is Image -> links++
                is Text -> if (!separators.matches(node.literal)) return false
                is HtmlInline -> if (linkOrImage.containsMatchIn(node.literal)) links++
                is SoftLineBreak, is HardLineBreak -> Unit
                else -> return false
            }
            node = node.next
        }
        return links > 0
    }

    /** HTML whose text, once its links and images are gone, is nothing but separators. */
    private fun onlyLinks(html: String): Boolean = separators.matches(tag.replace(linksAndImages.replace(html, ""), ""))

    /** The text a paragraph's own words spell, without their marks. */
    private fun literal(node: Node): String =
        if (node is Text) {
            node.literal
        } else {
            generateSequence(node.firstChild) { it.next }.joinToString("", transform = ::literal)
        }
}
