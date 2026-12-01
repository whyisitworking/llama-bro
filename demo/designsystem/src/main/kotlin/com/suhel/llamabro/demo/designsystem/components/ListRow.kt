package com.suhel.llamabro.demo.designsystem.components

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import com.suhel.llamabro.demo.designsystem.foundation.DemoSize
import com.suhel.llamabro.demo.designsystem.foundation.DemoSpacing
import com.suhel.llamabro.demo.designsystem.foundation.DemoType
import com.suhel.llamabro.demo.designsystem.foundation.LocalDemoColors
import com.suhel.llamabro.demo.designsystem.layout.isLargeText

/**
 * A [ListRow]'s title: [Standard], [Code] (a URL, a key), [Secondary] (bodyMedium, under a card's state line), or
 * [Danger] (standard, in the danger ink with its leading icon, for a row that starts a deletion).
 */
enum class ListRowTitle { Standard, Code, Secondary, Danger }

/**
 * A list row (Material's list item): an optional [leading] icon, the [title] over an optional [subtitle], then at the
 * end [trailing] text, an [end] slot, a [control] and a [chevron] when it opens a page. One line is 56 dp tall, two
 * lines 72 dp. 16 dp sits between its parts and 16 dp inside its own edges, so a row belongs in something that has no
 * padding of its own: a [GroupedList], a card, the drawer. The title is the same weight on every row; emphasis is for
 * a card's title, not a row's. [titleKind] steps it aside where the surface's one title-sized line is something else
 * (a model card's sizes, under its state line; a URL or a key), or the row starts a deletion. A row that
 * picks one of several is a [ChoiceRow].
 *
 * The title never loses its words to what follows it. [trailing] and [end] are text and status marks (a time, a chip,
 * a fit): below large font they sit at the end and a long title wraps beside them; at large font ([isLargeText]) they
 * move under the title and its subtitle. A text action ("Remove", "Unload") is an [end], so the words keep the width
 * at large font. A [control] (a switch, an icon button) acts on the row, so it stays at the end at every font scale
 * and the title wraps beside it, as does the chevron.
 */
@Composable
fun ListRow(
    title: String,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    leading: ImageVector? = null,
    trailing: String? = null,
    onClick: (() -> Unit)? = null,
    chevron: Boolean = false,
    titleKind: ListRowTitle = ListRowTitle.Standard,
    end: (@Composable () -> Unit)? = null,
    control: (@Composable () -> Unit)? = null,
    wrapSubtitle: Boolean = false,
) {
    val colors = LocalDemoColors.current
    val ink = if (titleKind == ListRowTitle.Danger) colors.danger else colors.ink
    var lines by remember { mutableIntStateOf(1) }
    // past two lines of text the glyph and the chevron stay by the first line instead of centring on all of them
    val tall = isTall(lines)
    Row(
        modifier
            .fillMaxWidth()
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
            .heightIn(min = if (subtitle != null) DemoSize.rowTwoLine else DemoSize.field)
            .padding(horizontal = DemoSpacing.item, vertical = rowPadding(tall)),
        verticalAlignment = rowAlignment(tall),
        horizontalArrangement = Arrangement.spacedBy(DemoSpacing.item),
    ) {
        if (leading != null) {
            Icon(
                leading,
                contentDescription = null,
                tint = ink,
                modifier = Modifier.size(DemoSize.icon),
            )
        }
        RowText(
            title = title,
            subtitle = subtitle,
            modifier = Modifier.weight(1f),
            onLines = { lines = it },
            tall = tall,
            wrapSubtitle = wrapSubtitle,
            titleColor = ink,
            titleStyle =
                when (titleKind) {
                    ListRowTitle.Standard, ListRowTitle.Danger -> DemoType.title
                    ListRowTitle.Code -> DemoType.code
                    ListRowTitle.Secondary -> DemoType.bodyMedium
                },
            trailing = if (trailing != null || end != null) ({ RowTrailing(trailing, end) }) else null,
        )
        if (control != null) Box(Modifier.onFirstLine(tall)) { control() }
        if (chevron) {
            Icon(
                DemoIcons.ChevronRight,
                contentDescription = null,
                tint = colors.muted,
                modifier = Modifier.size(DemoSize.icon),
            )
        }
    }
}

/**
 * A row's text action ("Remove", "Unload"), for its [ListRow.end]: a [QuietButton] that, once large font has moved it
 * under the words, starts on their line: the button's own padding is moved out of the way, the 48 dp target with it.
 * An action that removes something is in the [QuietButtonStyle.Danger] style.
 */
@Composable
fun RowAction(action: TextAction, modifier: Modifier = Modifier, style: QuietButtonStyle = QuietButtonStyle.Link) {
    val under = isLargeText()
    QuietButton(
        action.label,
        action.onClick,
        if (under) modifier.offset(x = -DemoSpacing.block) else modifier,
        style,
        align = if (under) QuietButtonAlign.Start else QuietButtonAlign.End,
    )
}

/**
 * A row's value, for its [ListRow.end], in a card whose other rows end in an icon or an action: its words end on the
 * text edge ([DemoSpacing.textEdge]), where their drawings do (D218). At large font it is under the title.
 */
@Composable
fun RowValue(text: String) {
    TrailingText(text, if (isLargeText()) Modifier else Modifier.padding(end = DemoSpacing.block))
}

/** A row's copy button, for its [ListRow.control]: the glyph's drawing ends on the text edge (D218). */
@Composable
fun RowCopyAction(label: String, onClick: () -> Unit) {
    val boxEnd = DemoSpacing.textEdge - (DemoSize.target - DemoSize.icon) / 2 - DemoSize.copyGlyphInset
    IconAction(
        DemoIcons.Copy,
        label,
        onClick,
        Modifier.offset(x = DemoSpacing.item - boxEnd),
        style = IconActionStyle.Muted,
    )
}

/**
 * A row's delete button, for its [ListRow.control]: what it starts asks in the row's place ([AskInPlace]), so the bin
 * itself is quiet. Its drawing ends on the text edge, as a document's does (D218).
 */
@Composable
fun RowDeleteAction(label: String, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val boxEnd = DemoSpacing.textEdge - (DemoSize.target - DemoSize.icon) / 2 - DemoSize.trailingGlyphInset
    IconAction(
        DemoIcons.Delete,
        label,
        onClick,
        modifier.offset(x = DemoSpacing.item - boxEnd),
        style = IconActionStyle.Muted,
    )
}

/**
 * The mark of a row that shows or hides more under it, for its [ListRow.control]: a chevron, pointing up while [open],
 * whose drawing ends on the text edge (D218). The row says which it is to a screen reader.
 */
@Composable
fun RowFoldMark(open: Boolean) {
    Icon(
        DemoIcons.ChevronDown,
        contentDescription = null,
        Modifier
            .padding(end = DemoSpacing.textEdge - DemoSpacing.item - DemoSize.foldGlyphInset)
            .size(DemoSize.icon)
            .rotate(if (open) HALF_TURN else 0f),
        tint = LocalDemoColors.current.muted,
    )
}

private const val HALF_TURN = 180f

/** A row's words: the [title] over its [subtitle] with the [trailing] part beside or, at large font, under them. */
@Composable
internal fun RowText(
    title: String,
    subtitle: String?,
    modifier: Modifier,
    titleStyle: TextStyle,
    trailing: (@Composable () -> Unit)?,
    onLines: ((Int) -> Unit)? = null,
    /** The row is [isTall]: a trailing part sits on the first line, not the middle. */
    tall: Boolean = false,
    /** The subtitle wraps to what it needs, for a state's sentence that must not be cut. */
    wrapSubtitle: Boolean = false,
    titleColor: Color = LocalDemoColors.current.ink,
) {
    val colors = LocalDemoColors.current
    val large = isLargeText()
    var titleLines by remember { mutableIntStateOf(1) }
    var subtitleLines by remember { mutableIntStateOf(0) }
    val total = titleLines + subtitleLines
    SideEffect { onLines?.invoke(total) }
    TitleFirst(
        stacked = large,
        tall = tall,
        modifier = modifier,
        title = {
            Text(
                title,
                color = titleColor,
                style = titleStyle,
                maxLines = TITLE_LINES,
                overflow = TextOverflow.Ellipsis,
                onTextLayout = { titleLines = it.lineCount },
            )
        },
        subtitle = {
            if (subtitle != null) {
                Text(
                    subtitle,
                    color = colors.muted,
                    style = DemoType.bodyMedium,
                    // at large font a settings line ("The model in memory, and when it's freed") needs a third
                    maxLines =
                        if (wrapSubtitle) {
                            Int.MAX_VALUE
                        } else if (large) {
                            SUBTITLE_LINES_LARGE
                        } else {
                            SUBTITLE_LINES
                        },
                    overflow = TextOverflow.Ellipsis,
                    onTextLayout = { subtitleLines = it.lineCount },
                )
            }
        },
        trailing = trailing,
    )
}

/** A row's [trailing] text and its [end] slot, side by side; the text ellipsises before the slot gives way. */
@Composable
internal fun RowTrailing(trailing: String?, end: (@Composable () -> Unit)?) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(DemoSpacing.item),
    ) {
        if (trailing != null) TrailingText(trailing, Modifier.weight(1f, fill = false))
        if (end != null) end()
    }
}

@Composable
private fun TrailingText(text: String, modifier: Modifier) {
    Text(
        text,
        modifier,
        color = LocalDemoColors.current.muted,
        style = DemoType.bodyMedium,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        textAlign = TextAlign.End,
    )
}

/**
 * A row's text block: the [title] over its [subtitle], with the [trailing] parts beside them, or under them when
 * [stacked]. Beside, the trailing parts take what the title's line leaves but never more than half the row, and the
 * title wraps in the rest.
 */
@Composable
private fun TitleFirst(
    stacked: Boolean,
    tall: Boolean,
    modifier: Modifier,
    title: @Composable () -> Unit,
    subtitle: @Composable () -> Unit,
    trailing: (@Composable () -> Unit)?,
) {
    Layout(contents = listOf(title, subtitle, trailing ?: {}), modifier = modifier) { slots, constraints ->
        val (titles, subtitles, trailings) = slots
        val width = if (constraints.hasBoundedWidth) constraints.maxWidth else constraints.minWidth
        val gap = DemoSpacing.item.roundToPx()
        val line = DemoSpacing.inline.roundToPx()
        val titleNeeds = titles.sumOf { it.maxIntrinsicWidth(Constraints.Infinity) }
        val beside = trailings.isEmpty() || !stacked
        val trailingMax = if (beside) maxOf(width / 2, width - gap - titleNeeds).coerceAtLeast(0) else width
        val trailingPlaced = trailings.map { it.measure(Constraints(maxWidth = trailingMax)) }
        val textWidth =
            if (beside && trailingPlaced.isNotEmpty()) {
                (width - gap - trailingPlaced.maxOf { it.width }).coerceAtLeast(0)
            } else {
                width
            }
        val text = Constraints(maxWidth = textWidth)
        val titlePlaced = titles.map { it.measure(text) }
        val subtitlePlaced = subtitles.map { it.measure(text) }
        val block = (titlePlaced + subtitlePlaced)
        val blockHeight = block.sumOf { it.height } + line * (block.size - 1).coerceAtLeast(0)
        val trailingHeight = trailingPlaced.maxOfOrNull { it.height } ?: 0
        val height =
            if (beside) {
                maxOf(blockHeight, trailingHeight)
            } else {
                blockHeight + line + trailingHeight
            }.coerceAtLeast(constraints.minHeight)
        layout(width, height) {
            var y = if (beside) (height - blockHeight) / 2 else 0
            for (part in block) {
                part.placeRelative(0, y)
                y += part.height + line
            }
            for (part in trailingPlaced) {
                if (beside) {
                    // on a tall row a part sits on the first line: its centre is half a line (12 dp) from the top
                    val top = if (tall) FIRST_LINE_HALF.roundToPx() - part.height / 2 else (height - part.height) / 2
                    part.placeRelative(width - part.width, top)
                } else {
                    part.placeRelative(0, y)
                }
            }
        }
    }
}

/** Half the height of a line of text: where a tall row's first line is centred. */
private val FIRST_LINE_HALF = FirstLineCentre

/** A row's title wraps rather than give way; past this many lines it ellipsises. */
private const val TITLE_LINES = 3

/** A subtitle's lines before it ellipsises, at normal and at large font. */
private const val SUBTITLE_LINES = 2

private const val SUBTITLE_LINES_LARGE = 3
