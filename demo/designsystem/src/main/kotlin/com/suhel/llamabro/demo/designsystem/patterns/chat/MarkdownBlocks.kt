package com.suhel.llamabro.demo.designsystem.patterns.chat

import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue

/** A run of text with its inline marks, as `:app`'s parser produces it; [link] is an http, https or mailto URL. */
@Immutable
data class MarkdownSpan(
    val text: String,
    val bold: Boolean = false,
    val italic: Boolean = false,
    val code: Boolean = false,
    val link: String? = null,
    val strike: Boolean = false,
    /** A footnote's number: small and raised. */
    val raised: Boolean = false,
)

/** How a table column's cells line up, from the GFM delimiter row (`:--`, `:-:`, `--:`); none reads as [Start]. */
enum class MarkdownAlignment { Start, Center, End }

/** One block of a reply. The parser keeps finished blocks' instances when text is appended, so they don't redraw. */
@Immutable
sealed interface MarkdownBlock {
    @Immutable data class Paragraph(val spans: List<MarkdownSpan>) : MarkdownBlock

    /**
     * A heading of [level] 1 to 6, each level its own reply role, with a rule under 1 and 2; on a page, every level the
     * quiet label ([MarkdownText]).
     */
    @Immutable data class Heading(val level: Int, val spans: List<MarkdownSpan>) : MarkdownBlock

    @Immutable data class Code(val language: String?, val text: String) : MarkdownBlock

    /**
     * One list entry: [spans] is its first paragraph, beside the marker ([index] when [ordered]); [blocks] is what the
     * item holds under it, hung on the same indent: a nested list's items, more paragraphs, code. [startsList] marks a
     * list's first item, so a list right after another one keeps a block's gap from it.
     */
    @Immutable data class ListItem(
        val ordered: Boolean,
        val index: Int,
        val spans: List<MarkdownSpan>,
        val blocks: List<MarkdownBlock> = emptyList(),
        val startsList: Boolean = false,
        /** A task's box, in the marker's place: done or not; null for any other item. */
        val checked: Boolean? = null,
    ) : MarkdownBlock

    /** A block quote and the blocks inside it, a nested quote among them. */
    @Immutable data class Quote(val blocks: List<MarkdownBlock>) : MarkdownBlock

    /** A GFM table: the [header] row's cells, the body [rows] (each as wide as the header), each column's alignment. */
    @Immutable data class Table(
        val alignments: List<MarkdownAlignment>,
        val header: List<List<MarkdownSpan>>,
        val rows: List<List<List<MarkdownSpan>>>,
    ) : MarkdownBlock

    /** The footnotes the text names, numbered from 1 in the order it names them, under a thin line at its end. */
    @Immutable data class Footnotes(val notes: List<List<MarkdownBlock>>) : MarkdownBlock

    /** A thematic break (`---`, `***`, `* * *`). */
    @Immutable data object Rule : MarkdownBlock
}

/** A parsed reply: its blocks in order. */
@Immutable
data class MarkdownBlocks(val blocks: List<MarkdownBlock>)
