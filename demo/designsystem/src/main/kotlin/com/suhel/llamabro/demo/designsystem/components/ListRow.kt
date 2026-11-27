package com.suhel.llamabro.demo.designsystem.components

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import com.suhel.llamabro.demo.designsystem.foundation.DemoSize
import com.suhel.llamabro.demo.designsystem.foundation.DemoSpacing
import com.suhel.llamabro.demo.designsystem.foundation.DemoType
import com.suhel.llamabro.demo.designsystem.foundation.LocalDemoColors
import com.suhel.llamabro.demo.designsystem.layout.isLargeText
import com.suhel.llamabro.demo.designsystem.layout.vertical

/**
 * A list row (Material's list item): an optional [leading] icon, the [title] over an optional [subtitle], then at the
 * end [trailing] text, an [end] slot, a [control], a check when [selected], and a [chevron] when it opens a page. One
 * line is 56 dp
 * tall ([dense], 48 dp: still a whole touch target), two lines 72 dp. 16 dp sits between its parts and 16 dp inside
 * its own edges, so a row belongs in something that has no padding of its own: a [GroupedList], a card, the drawer.
 * The title is the same weight on every row; emphasis is for a card's title, not a row's. [titleStyle] steps it down
 * where the surface's one title-sized line is something else (a model card's sizes, under its state line).
 *
 * The title never loses its words to what follows it. [trailing] and [end] are text and status
 * marks (a time, a chip, a fit): below large font they sit at the end and a long title wraps beside them; at large
 * font ([isLargeText]) they move under the title and its subtitle. A [control] (a switch, a button such as "Unload")
 * acts on the row, so it stays at the end at every font scale and the title wraps beside it, as do the check and the
 * chevron.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun ListRow(
    title: String,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    leading: ImageVector? = null,
    trailing: String? = null,
    selected: Boolean = false,
    chevron: Boolean = false,
    dense: Boolean = false,
    onClick: (() -> Unit)? = null,
    onLongClick: (() -> Unit)? = null,
    end: (@Composable () -> Unit)? = null,
    control: (@Composable () -> Unit)? = null,
    titleStyle: TextStyle = DemoType.title,
) {
    val colors = LocalDemoColors.current
    Row(
        modifier
            .fillMaxWidth()
            .then(if (selected) Modifier.semantics { this.selected = true } else Modifier)
            .then(
                if (onClick != null || onLongClick != null) {
                    Modifier.combinedClickable(onClick = onClick ?: {}, onLongClick = onLongClick)
                } else {
                    Modifier
                },
            ).heightIn(
                min =
                    when {
                        subtitle != null -> DemoSize.rowTwoLine

                        // a dense row is one touch target tall
                        dense -> DemoSize.target

                        else -> DemoSize.field
                    },
            ).padding(horizontal = DemoSpacing.item, vertical = DemoSpacing.block),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(DemoSpacing.item),
    ) {
        if (leading != null) {
            Icon(leading, contentDescription = null, tint = colors.ink, modifier = Modifier.size(DemoSize.icon))
        }
        val large = isLargeText()
        TitleFirst(
            stacked = large,
            modifier = Modifier.weight(1f),
            title = {
                Text(
                    title,
                    color = colors.ink,
                    style = titleStyle,
                    maxLines = TITLE_LINES,
                    overflow = TextOverflow.Ellipsis,
                )
            },
            subtitle = {
                if (subtitle != null) {
                    Text(
                        subtitle,
                        color = colors.muted,
                        style = DemoType.bodyMedium,
                        // at large font a settings line ("The model in memory, and when it's freed") needs a third
                        maxLines = if (large) SUBTITLE_LINES_LARGE else SUBTITLE_LINES,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            },
            trailing = if (trailing != null || end != null) ({ RowTrailing(trailing, end) }) else null,
        )
        if (control != null) control()
        if (selected) {
            Icon(
                DemoIcons.Check,
                contentDescription = null,
                tint = colors.accent,
                modifier = Modifier.size(DemoSize.icon),
            )
        }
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

/** A row's [trailing] text and its [end] slot, side by side; the text ellipsises before the slot gives way. */
@Composable
private fun RowTrailing(trailing: String?, end: (@Composable () -> Unit)?) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(DemoSpacing.item),
    ) {
        if (trailing != null) {
            Text(
                trailing,
                Modifier.weight(1f, fill = false),
                color = LocalDemoColors.current.muted,
                style = DemoType.bodyMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                textAlign = TextAlign.End,
            )
        }
        if (end != null) end()
    }
}

/**
 * A row's text block: the [title] over its [subtitle], with the [trailing] parts beside them, or under them when
 * [stacked]. Beside, the trailing parts take what the title's line leaves but never more than half the row, and the
 * title wraps in the rest.
 */
@Composable
private fun TitleFirst(
    stacked: Boolean,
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
                    part.placeRelative(width - part.width, (height - part.height) / 2)
                } else {
                    part.placeRelative(0, y)
                }
            }
        }
    }
}

/** A row's title wraps rather than give way; past this many lines it ellipsises. */
private const val TITLE_LINES = 3

/** A subtitle's lines before it ellipsises, at normal and at large font. */
private const val SUBTITLE_LINES = 2

private const val SUBTITLE_LINES_LARGE = 3
