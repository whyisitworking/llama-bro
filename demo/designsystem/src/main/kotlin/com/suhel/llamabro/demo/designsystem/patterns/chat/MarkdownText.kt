package com.suhel.llamabro.demo.designsystem.patterns.chat

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.text
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.LinkInteractionListener
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.ResolvedTextDirection
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.withLink
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.suhel.llamabro.demo.designsystem.R
import com.suhel.llamabro.demo.designsystem.effects.edgeFade
import com.suhel.llamabro.demo.designsystem.foundation.DemoColors
import com.suhel.llamabro.demo.designsystem.foundation.DemoShapes
import com.suhel.llamabro.demo.designsystem.foundation.DemoSize
import com.suhel.llamabro.demo.designsystem.foundation.DemoSpacing
import com.suhel.llamabro.demo.designsystem.foundation.DemoType
import com.suhel.llamabro.demo.designsystem.foundation.LocalDemoColors
import com.suhel.llamabro.demo.designsystem.foundation.animationsDisabled
import com.suhel.llamabro.demo.designsystem.foundation.codeTint
import com.suhel.llamabro.demo.designsystem.foundation.zebraFill
import com.suhel.llamabro.demo.designsystem.layout.vertical
import com.suhel.llamabro.demo.designsystem.patterns.models.ink

/**
 * Renders parsed markdown (parsing stays in `:app`): paragraphs and list items in the body style, headings in the
 * title roles, quotes muted behind a soft bar, tables and code scrolling sideways, a rule as a hairline. Links open in
 * the browser (`:app` keeps links to http, https and mailto only), unless [onLink] is given: then a tap hands it the
 * link instead (a model's page opens a linked model in its own sheet, D156).
 *
 * A [page] (a model's page under its card) sits under the card's own lines, quiet (D123): small airy text in the muted
 * ink, every heading a soft quiet label, links muted with their underline, so the app speaks first and the page's H1
 * never outweighs the model's name; a table narrower than the page spans its width.
 */
@Composable
fun MarkdownText(
    blocks: MarkdownBlocks,
    onCopyCode: (String) -> Unit,
    modifier: Modifier = Modifier,
    page: Boolean = false,
    onLink: ((String) -> Unit)? = null,
    /** The running text's ink where the style's own isn't wanted: a [page]'s highlighted passage reads in the ink. */
    ink: Color? = null,
    /** Text still being written: its newest words, at the end of its last line, fade in as they land (D253). */
    fadeEnd: Boolean = false,
) {
    CompositionLocalProvider(
        LocalPage provides page,
        LocalOnLink provides onLink,
        LocalInk provides ink,
        LocalFadeEnd provides fadeEnd,
    ) {
        Column(modifier) { MarkdownBlockList(blocks.blocks, onCopyCode, muted = false, depth = 0) }
    }
}

/** The test tags of the scale's marks: the rule under an H1 and an H2, and a zebra row's cells. */
internal const val HEADING_RULE = "md_heading_rule"
internal const val ZEBRA_ROW = "md_row_zebra"

private const val H2 = 2
private const val H6 = 6

/** True inside a model's page ([MarkdownText]'s `page`), however deep in lists and quotes. */
private val LocalPage = staticCompositionLocalOf { false }

/** [MarkdownText]'s `ink`: the running text's colour when the caller sets one. */
private val LocalInk = staticCompositionLocalOf<Color?> { null }

/** [MarkdownText]'s `fadeEnd`, kept only down the last block's path, so only the text's end fades. */
private val LocalFadeEnd = compositionLocalOf { false }

/** [MarkdownText]'s `onLink`: who a tapped link goes to; null leaves it to the platform, which opens it. */
private val LocalOnLink = staticCompositionLocalOf<((String) -> Unit)?> { null }

/**
 * A heading's role: a reply's in the serif like its text, GitHub's ladder, one role per level from H1 to H6 (D150,
 * D181); on a page every level is the quiet label, soft and Medium (D123), so nothing in the card's scroll outweighs
 * its own lines and the page's H1 stays a label.
 */
@Composable
private fun headingStyle(level: Int): TextStyle =
    when {
        LocalPage.current -> DemoType.quietLabel
        level == 1 -> DemoType.replyH1
        level == 2 -> DemoType.replyH2
        level == 3 -> DemoType.replyH3
        level == 4 -> DemoType.replyH4
        level == 5 -> DemoType.replyH5
        else -> DemoType.replyH6
    }

/**
 * The running text's role: a reply's body on its looser line (D125); a page's small airy text, under the card's own
 * facts (D123).
 */
@Composable
private fun bodyStyle(): TextStyle = if (LocalPage.current) DemoType.pageBody else DemoType.replyBody

/** Blocks one after another, with the gaps of [gapBefore]; [depth] is how deep in lists they are (for the bullet). */
@Composable
private fun MarkdownBlockList(blocks: List<MarkdownBlock>, onCopyCode: (String) -> Unit, muted: Boolean, depth: Int) {
    val page = LocalPage.current
    val fading = LocalFadeEnd.current
    blocks.forEachIndexed { index, block ->
        if (index > 0) Spacer(Modifier.height(gapBefore(blocks[index - 1], block, page)))
        CompositionLocalProvider(LocalFadeEnd provides (fading && index == blocks.lastIndex)) {
            MarkdownBlockView(block, onCopyCode, muted, depth)
        }
    }
}

// GitHub's rhythm on our grid (D181): a heading opens a section ([DemoSpacing.section] above it) and sits
// [DemoSpacing.item] over what it heads, a rule has a section's margin each side, and list items group tighter than
// other blocks ([DemoSpacing.inline] against [DemoSpacing.block]). A page stays close: a heading [DemoSpacing.item]
// above and a block's gap below, a rule as any block
private fun gapBefore(previous: MarkdownBlock, block: MarkdownBlock, page: Boolean): Dp =
    when {
        page && block is MarkdownBlock.Heading -> {
            DemoSpacing.item
        }

        page -> {
            blockGap(previous, block)
        }

        block is MarkdownBlock.Heading || block is MarkdownBlock.Rule || previous is MarkdownBlock.Rule -> {
            DemoSpacing.section
        }

        previous is MarkdownBlock.Heading -> {
            DemoSpacing.item
        }

        else -> {
            blockGap(previous, block)
        }
    }

private fun blockGap(previous: MarkdownBlock, block: MarkdownBlock): Dp =
    if (previous is MarkdownBlock.ListItem && block is MarkdownBlock.ListItem && !block.startsList) {
        DemoSpacing.inline
    } else {
        DemoSpacing.block
    }

/**
 * The bullet of an unordered item [depth] lists deep: a disc, then a ring, then a square, drawn where the body font's
 * own bullet would sit. The ring and square glyphs aren't in the body font, and a fallback font's taller line would
 * push the item's rows apart, so a hidden "•" sets the line and its bounds place the shape.
 */
@Composable
private fun Bullet(depth: Int, color: Color, modifier: Modifier = Modifier) {
    var glyph by remember { mutableStateOf(Rect.Zero) }
    Text(
        "\u2022",
        modifier.drawBehind {
            val radius = DemoSize.bullet.toPx() / 2
            val stroke = DemoSize.hairline.toPx()
            when (depth % 3) {
                0 -> drawCircle(color, radius, glyph.center)
                1 -> drawCircle(color, radius - stroke / 2, glyph.center, style = Stroke(stroke))
                else -> drawRect(color, glyph.center - Offset(radius, radius), Size(radius * 2, radius * 2))
            }
        },
        color = Color.Transparent,
        style = bodyStyle(),
        textAlign = TextAlign.End,
        onTextLayout = { glyph = it.getBoundingBox(0) },
    )
}

@Composable
private fun MarkdownBlockView(block: MarkdownBlock, onCopyCode: (String) -> Unit, muted: Boolean, depth: Int) {
    val colors = LocalDemoColors.current
    // a page's text is muted throughout (D123): the card's own lines are the ink; a reply's body is the reply ink, a
    // step softer than its headings and bold, which stay the ink
    val ink = textInk(colors, muted)
    when (block) {
        is MarkdownBlock.Paragraph -> {
            RunText(
                rememberSpans(block.spans, colors, LocalPage.current, strongOf(colors, ink)),
                color = ink,
                style = bodyStyle(),
            )
        }

        is MarkdownBlock.Heading -> {
            Column {
                RunText(
                    rememberSpans(block.spans, colors, LocalPage.current),
                    Modifier.semantics { heading() },
                    // a page's headings are its quietest labels, soft (D123); a reply's H6 is muted, as GitHub's
                    color =
                        when {
                            LocalPage.current -> colors.soft
                            muted || block.level >= H6 -> colors.muted
                            else -> colors.ink
                        },
                    style = headingStyle(block.level),
                )
                // GitHub's hairline under H1 and H2, a block's gap under the text, part of the heading
                if (block.level <= H2 && !LocalPage.current) {
                    Spacer(Modifier.height(DemoSpacing.block))
                    Box(
                        Modifier
                            .testTag(HEADING_RULE)
                            .fillMaxWidth()
                            .height(DemoSize.hairline)
                            .background(colors.hairline),
                    )
                }
            }
        }

        is MarkdownBlock.Code -> {
            CodeBlock(code = block.text, onCopy = { onCopyCode(block.text) }, language = block.language)
        }

        is MarkdownBlock.ListItem -> {
            MarkdownListItem(block, onCopyCode, muted, depth)
        }

        is MarkdownBlock.Quote -> {
            Row(Modifier.height(IntrinsicSize.Min)) {
                Box(Modifier.width(DemoSize.track).fillMaxHeight().background(colors.hairline, CircleShape))
                Column(Modifier.padding(start = DemoSpacing.compact)) {
                    MarkdownBlockList(block.blocks, onCopyCode, muted = true, depth = depth)
                }
            }
        }

        is MarkdownBlock.Table -> {
            MarkdownTable(block, ink)
        }

        is MarkdownBlock.Footnotes -> {
            Column(verticalArrangement = Arrangement.spacedBy(DemoSpacing.block)) {
                Box(Modifier.fillMaxWidth().height(DemoSize.hairline).background(colors.hairline))
                block.notes.forEachIndexed { index, note ->
                    Hung({ marker ->
                        Text(
                            "${index + 1}.",
                            marker,
                            color = colors.muted,
                            style = bodyStyle(),
                            textAlign = TextAlign.End,
                        )
                    }) { MarkdownBlockList(note, onCopyCode, muted = true, depth = depth) }
                }
            }
        }

        MarkdownBlock.Rule -> {
            // a reply's rule is GitHub's thick one; a page's stays a hairline (D123)
            val thickness = if (LocalPage.current) DemoSize.hairline else DemoSize.track
            Box(Modifier.fillMaxWidth().height(thickness).background(colors.hairline))
        }
    }
}

/**
 * A list item: the marker right-aligned in a column wider than "9.", then the text, so every item's text starts at one
 * edge (the hang of §8.10); what the item holds, a nested list among it, hangs on the same edge, one hang deeper.
 */
@Composable
private fun MarkdownListItem(item: MarkdownBlock.ListItem, onCopyCode: (String) -> Unit, muted: Boolean, depth: Int) {
    val colors = LocalDemoColors.current
    val checked = item.checked
    Hung({ marker ->
        when {
            checked != null -> {
                val words = stringResource(if (checked) R.string.ds_task_done else R.string.ds_task_to_do)
                Text(
                    if (checked) "\u2611" else "\u2610",
                    marker.semantics { contentDescription = words },
                    color = colors.muted,
                    style = bodyStyle(),
                    textAlign = TextAlign.End,
                )
            }

            item.ordered -> {
                Text("${item.index}.", marker, color = colors.muted, style = bodyStyle(), textAlign = TextAlign.End)
            }

            else -> {
                Bullet(depth, colors.muted, marker)
            }
        }
    }) {
        if (item.spans.isNotEmpty()) {
            val ink = textInk(colors, muted)
            RunText(
                rememberSpans(item.spans, colors, LocalPage.current, strongOf(colors, ink)),
                color = ink,
                style = bodyStyle(),
            )
        }
        if (item.blocks.isNotEmpty()) {
            if (item.spans.isNotEmpty()) {
                val first = item.blocks.first()
                Spacer(
                    Modifier.height(if (first is MarkdownBlock.ListItem) DemoSpacing.inline else DemoSpacing.block),
                )
            }
            MarkdownBlockList(item.blocks, onCopyCode, muted, depth + 1)
        }
    }
}

/** A [marker], right-aligned in a column wider than "9.", and the [content] hung beside it on one edge. */
@Composable
private fun Hung(marker: @Composable (Modifier) -> Unit, content: @Composable ColumnScope.() -> Unit) {
    Row {
        // the minimum is inside the gap, not around it, or each number's own width would move the text
        marker(Modifier.padding(end = DemoSpacing.block).widthIn(min = DemoSpacing.section))
        Column(content = content)
    }
}

/**
 * A table, GitHub's (D181): a bold header over one hairline, every second body row on a faint ink tint over its ground,
 * all inside a hairline frame, each column as wide as its widest cell and aligned as the delimiter row says. Cells
 * don't wrap; a wide table scrolls sideways, like code. On a page a narrower table spans the width, its columns
 * sharing what is left.
 */
@Composable
private fun MarkdownTable(table: MarkdownBlock.Table, ink: Color) {
    val colors = LocalDemoColors.current
    val page = LocalPage.current
    // the width the table may span, read from the outer constraints as it is measured: no subcomposition, so a table
    // in a quote (whose bar asks its blocks for their intrinsic height) still measures
    val span = remember { IntArray(1) }
    Box(
        Modifier
            .fillMaxWidth()
            .layout { measurable, constraints ->
                span[0] = if (page && constraints.hasBoundedWidth) constraints.maxWidth else 0
                val placeable = measurable.measure(constraints)
                layout(placeable.width, placeable.height) { placeable.place(0, 0) }
            },
    ) {
        val sideways = rememberScrollState()
        // a table wider than the page fades at its end while it can scroll on: cut mid-header, it read as
        // the table's end
        Box(Modifier.edgeFade({ sideways.canScrollForward }, horizontal = true).horizontalScroll(sideways)) {
            Layout(
                content = {
                    table.alignments.forEachIndexed { column, alignment ->
                        // every cell is one line of one style, so the columns' rows line up; each cell fills its
                        // column's width
                        Column {
                            MarkdownCell(
                                table.header.getOrElse(column) { emptyList() },
                                alignment,
                                ink,
                                header = true,
                                ruled = table.rows.isNotEmpty(),
                                zebra = false,
                            )
                            table.rows.forEachIndexed { row, cells ->
                                MarkdownCell(
                                    cells.getOrElse(column) { emptyList() },
                                    alignment,
                                    ink,
                                    header = false,
                                    ruled = false,
                                    zebra = row % 2 == 1,
                                )
                            }
                        }
                    }
                },
                modifier =
                    Modifier
                        .border(DemoSize.hairline, colors.hairline, DemoShapes.codeBlock)
                        .clip(DemoShapes.codeBlock),
            ) { columns, _ ->
                val widths = columns.map { it.maxIntrinsicWidth(Constraints.Infinity) }.toMutableList()
                spread(widths, span[0])
                val placed = columns.mapIndexed { i, column -> column.measure(Constraints.fixedWidth(widths[i])) }
                layout(widths.sum(), placed.maxOfOrNull { it.height } ?: 0) {
                    var x = 0
                    for (column in placed) {
                        column.placeRelative(x, 0)
                        x += column.width
                    }
                }
            }
        }
    }
}

/** Widens [widths] to sum to [span] when they fall short, the extra shared evenly; a wider table keeps its widths. */
internal fun spread(widths: MutableList<Int>, span: Int) {
    val extra = span - widths.sum()
    if (extra <= 0 || widths.isEmpty()) return
    for (i in widths.indices) widths[i] += extra / widths.size + if (i < extra % widths.size) 1 else 0
}

@Composable
private fun MarkdownCell(
    spans: List<MarkdownSpan>,
    alignment: MarkdownAlignment,
    ink: Color,
    header: Boolean,
    ruled: Boolean,
    zebra: Boolean,
) {
    val colors = LocalDemoColors.current
    val rule = colors.hairline
    RunText(
        rememberSpans(spans, colors, LocalPage.current, strongOf(colors, ink)),
        Modifier
            .fillMaxWidth()
            .then(if (zebra) Modifier.background(colors.zebraFill).testTag(ZEBRA_ROW) else Modifier)
            .drawBehind {
                if (ruled) {
                    val y = size.height - DemoSize.hairline.toPx() / 2
                    drawLine(rule, Offset(0f, y), Offset(size.width, y), DemoSize.hairline.toPx())
                }
            }.padding(horizontal = DemoSpacing.compact, vertical = DemoSpacing.block),
        color = ink,
        style =
            when {
                !LocalPage.current -> if (header) DemoType.tableHeader else DemoType.body
                header -> DemoType.quietLabel
                else -> DemoType.pageBody
            },
        textAlign =
            when (alignment) {
                MarkdownAlignment.Start -> TextAlign.Start
                MarkdownAlignment.Center -> TextAlign.Center
                MarkdownAlignment.End -> TextAlign.End
            },
        softWrap = false,
        maxLines = 1,
    )
}

/** The running text's ink: a reply's body the reply ink, a page's or a quote's muted. */
@Composable
private fun textInk(colors: DemoColors, muted: Boolean): Color =
    LocalInk.current ?: if (muted || LocalPage.current) colors.muted else colors.reply

/** Bold in a reply's body stays the ink, a step over the reply ink around it; elsewhere it keeps its text's colour. */
private fun strongOf(colors: DemoColors, ink: Color): Color = if (ink == colors.reply) colors.ink else Color.Unspecified

/**
 * A paragraph's text with the ranges of its inline code, which [RunText] tints. [text] is what is drawn, with a hair
 * space beside each code run; [plain] is the same text without them (links and styles alike), which a screen reader
 * is given.
 */
@Immutable
private class Runs(val text: AnnotatedString, val code: List<IntRange>, val plain: AnnotatedString)

/** A hair space on each side of inline code: the room its tint takes beside the glyphs. */
private const val HAIR_SPACE = '\u200A'

@Composable
private fun rememberSpans(
    spans: List<MarkdownSpan>,
    colors: DemoColors,
    page: Boolean = false,
    strong: Color = Color.Unspecified,
): Runs {
    val onLink = LocalOnLink.current
    // the text is built again only when a handler comes or goes, not each time its lambda is a new instance
    val handler by rememberUpdatedState(onLink)
    val handled = onLink != null
    return remember(spans, colors, page, strong, handled) {
        val code = mutableListOf<IntRange>()

        fun build(pad: Boolean) =
            buildAnnotatedString {
                for (span in spans) {
                    val style = spanStyle(span, strong)
                    val start = length
                    if (span.code && pad) append(HAIR_SPACE)
                    if (span.link != null) {
                        val linkStyle =
                            // on a page a link reads but doesn't call: muted, with its underline (D123)
                            TextLinkStyles(
                                SpanStyle(
                                    color = if (page) colors.muted else colors.accent,
                                    textDecoration = TextDecoration.Underline,
                                ),
                            )
                        val url = span.link
                        val listener = if (handled) LinkInteractionListener { handler?.invoke(url) } else null
                        withLink(
                            LinkAnnotation.Url(url, linkStyle, listener),
                        ) { withStyle(style) { append(span.text) } }
                    } else {
                        withStyle(style) { append(span.text) }
                    }
                    if (span.code && pad) {
                        append(HAIR_SPACE)
                        code += start until length
                    }
                }
            }
        Runs(build(pad = true), code, build(pad = false))
    }
}

/** A run's own marks: bold in [strong] and SemiBold, italic, struck through, inline code's monospace. */
private fun spanStyle(span: MarkdownSpan, strong: Color): SpanStyle =
    SpanStyle(
        fontWeight = if (span.bold) FontWeight.SemiBold else null,
        color = if (span.bold) strong else Color.Unspecified,
        fontStyle = if (span.italic) FontStyle.Italic else null,
        textDecoration = if (span.strike) TextDecoration.LineThrough else null,
    ).merge(if (span.code) DemoType.replyInlineCode else SpanStyle())
        .merge(if (span.raised) DemoType.replyRaised else SpanStyle())

/**
 * [Text] for a run of markdown: inline code sits on a rounded tint behind its glyphs (GitHub's `code`), drawn from the
 * text's own layout so it follows a wrapped line, instead of a span background, which is a square box a line high.
 */
@Composable
private fun RunText(
    runs: Runs,
    modifier: Modifier = Modifier,
    color: Color,
    style: TextStyle,
    textAlign: TextAlign = TextAlign.Unspecified,
    softWrap: Boolean = true,
    maxLines: Int = Int.MAX_VALUE,
) {
    var layout by remember { mutableStateOf<TextLayoutResult?>(null) }
    val tint = LocalDemoColors.current.codeTint
    val fade = LocalFadeEnd.current && !animationsDisabled()
    Text(
        runs.text,
        modifier
            .then(
                if (fade) {
                    // its own layer, so the fade takes the glyphs' alpha and nothing under them
                    Modifier
                        .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
                        .drawWithContent {
                            drawContent()
                            layout?.let { drawFadeEnd(it) }
                        }
                } else {
                    Modifier
                },
            ).then(
                if (runs.code.isEmpty()) {
                    Modifier
                } else {
                    // the hair spaces are for the eye: a screen reader reads the text without them, its links as they are.
                    // The text layout it is given is still the drawn one, so stepping by character lands two characters off
                    // after each code span; links and whole-paragraph reading are unaffected
                    Modifier
                        .semantics { text = runs.plain }
                        .drawBehind { layout?.let { drawInlineCode(runs.code, it, tint) } }
                },
            ),
        color = color,
        style = style,
        textAlign = textAlign,
        softWrap = softWrap,
        maxLines = maxLines,
        onTextLayout = { layout = it },
    )
}

/**
 * The end of the text's last line drawn through a short fade, from whole to clear at its last glyph (D253): a word
 * lands faint and firms up as the next ones push the line on. The last line's end is its right in left-to-right text,
 * its left in right-to-left.
 */
private fun DrawScope.drawFadeEnd(layout: TextLayoutResult) {
    val text = layout.layoutInput.text
    if (text.isEmpty()) return
    val line = layout.lineCount - 1
    val ltr = layout.getParagraphDirection(text.length - 1) == ResolvedTextDirection.Ltr
    val start = layout.getLineLeft(line)
    val end = layout.getLineRight(line)
    val width = minOf(FadeEndWidth.toPx(), end - start)
    if (width <= 0f) return
    val from = if (ltr) end - width else start
    val top = layout.getLineTop(line)
    val shade =
        Brush.horizontalGradient(
            if (ltr) listOf(Color.Black, Color.Transparent) else listOf(Color.Transparent, Color.Black),
            startX = from,
            endX = from + width,
        )
    drawRect(shade, Offset(from, top), Size(width, layout.getLineBottom(line) - top), blendMode = BlendMode.DstIn)
}

/** How much of the last line's end fades: about a word. */
private val FadeEndWidth = 32.dp

/**
 * Fills each line's part of every [code] range with a rounded [tint]: the glyphs' width, and the line's height less
 * [DemoSpacing.inline] above and below, so the tint stands about as tall as the monospace. A line that mixes
 * directions can split a range into pieces with other text between them: each piece, its glyph boxes that touch, gets
 * its own tint, so only the code's glyphs are marked.
 */
private fun DrawScope.drawInlineCode(code: List<IntRange>, layout: TextLayoutResult, tint: Color) {
    val inset = DemoSpacing.inline.toPx()
    val last = layout.layoutInput.text.length - 1
    for (range in code) {
        val first = range.first.coerceAtMost(last)
        val end = range.last.coerceAtMost(last)
        for (line in layout.getLineForOffset(first)..layout.getLineForOffset(end)) {
            val from = maxOf(first, layout.getLineStart(line))
            val to = minOf(end, layout.getLineEnd(line, visibleEnd = true) - 1)
            if (to < from) continue
            val top = layout.getLineTop(line)
            val bottom = layout.getLineBottom(line)
            val room = if (bottom - top > inset * 2) inset else 0f
            for ((left, right) in contiguousSpans((from..to).map { layout.getBoundingBox(it) })) {
                translate(left, top + room) {
                    drawOutline(
                        DemoShapes.inlineCode.createOutline(
                            Size(right - left, bottom - top - room * 2),
                            layoutDirection,
                            this,
                        ),
                        tint,
                    )
                }
            }
        }
    }
}

/** The x extents of [boxes] that touch or overlap, left to right: one for a line of a single direction. */
private fun contiguousSpans(boxes: List<Rect>): List<Pair<Float, Float>> {
    val spans = mutableListOf<Pair<Float, Float>>()
    for (box in boxes.sortedBy { it.left }) {
        val open = spans.lastOrNull()
        if (open != null && box.left <= open.second + 0.5f) {
            spans[spans.lastIndex] = open.first to maxOf(open.second, box.right)
        } else {
            spans += box.left to box.right
        }
    }
    return spans
}
