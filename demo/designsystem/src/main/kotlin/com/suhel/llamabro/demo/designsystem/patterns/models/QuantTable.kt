package com.suhel.llamabro.demo.designsystem.patterns.models

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectable
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.suhel.llamabro.demo.designsystem.components.DividerInset
import com.suhel.llamabro.demo.designsystem.components.RadioMark
import com.suhel.llamabro.demo.designsystem.foundation.DemoAlpha
import com.suhel.llamabro.demo.designsystem.foundation.DemoMeasure
import com.suhel.llamabro.demo.designsystem.foundation.DemoSize
import com.suhel.llamabro.demo.designsystem.foundation.DemoSpacing
import com.suhel.llamabro.demo.designsystem.foundation.DemoType
import com.suhel.llamabro.demo.designsystem.foundation.LocalDemoColors
import com.suhel.llamabro.demo.designsystem.layout.LARGE_TEXT_SCALE

/** The columns start on a choice's text, after its mark, in the rows, the heads over them and the fact under them. */
private val QuantPadding = PaddingValues(start = DividerInset.Choice.start, end = DemoSpacing.item)

/**
 * The quant table's grid: the size and fit columns are sized in sp so they grow with the font. At large font
 * ([LARGE_TEXT_SCALE]) the three columns no longer fit a phone's width, so each row stacks the quant over size and fit
 * (still one height for every row).
 */
@Immutable
private class QuantGrid(val stacked: Boolean, val sizeWidth: Dp, val fitWidth: Dp, val rowHeight: Dp)

@Composable
private fun rememberQuantGrid(): QuantGrid {
    val density = LocalDensity.current
    return remember(density) {
        with(density) {
            val stacked = fontScale >= LARGE_TEXT_SCALE
            QuantGrid(
                stacked = stacked,
                sizeWidth = DemoMeasure.quantSizeColumn.toDp(),
                fitWidth = DemoMeasure.quantFitColumn.toDp(),
                rowHeight =
                    if (stacked) {
                        DemoMeasure.quantStackedLine.toDp() * 2 + DemoSpacing.item + DemoSpacing.inline
                    } else {
                        DemoSize.target
                    },
            )
        }
    }
}

/** The column heads over [QuantRow]s ("Quant", "Size", "On this phone"), on the same grid. */
@Composable
fun QuantHeader(quant: String, size: String, fit: String, modifier: Modifier = Modifier) {
    val colors = LocalDemoColors.current
    val grid = rememberQuantGrid()
    val style = DemoType.quietLabel
    Row(modifier.fillMaxWidth().padding(QuantPadding).padding(bottom = DemoSpacing.inline)) {
        Text(
            quant,
            Modifier.weight(1f),
            color = colors.soft,
            style = style,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        if (!grid.stacked) {
            Text(
                size,
                Modifier.width(grid.sizeWidth),
                color = colors.soft,
                style = style,
                maxLines = 1,
            )
        }
        Text(
            fit,
            if (grid.stacked) Modifier else Modifier.width(grid.fitWidth),
            color = colors.soft,
            style = style,
            maxLines = 1,
            textAlign = TextAlign.End,
        )
    }
}

/**
 * One file of a model in the Advanced list, in three aligned columns centred on one line, with or without a note under
 * it: the [quant], its [size] and how it runs here, a [symbol] (a [FitSymbol]). The quant is plain label text, not a
 * pill (a pill is a state's). Every row has the same height, whatever it holds. It is a row of a list whose dividers
 * start at [DividerInset.Choice]: a [RadioMark] before the quant, a dot in the one that is [selected], as every choice
 * has, and no outline. An [included] row (a file already on the phone) can't be picked. [note] ("Recommended", "On
 * phone") is a word under the quant; [notes] reserves its line on every row of a list, so the rows stay one height. A
 * [flat] row is in no list: a fact under it (the image reader, "Included"), not a choice, with no mark.
 */
@Composable
fun QuantRow(
    quant: String,
    size: String,
    selected: Boolean,
    modifier: Modifier = Modifier,
    included: Boolean = false,
    onClick: () -> Unit = {},
    note: String? = null,
    notes: Boolean = note != null,
    flat: Boolean = false,
    symbol: @Composable () -> Unit,
) {
    val colors = LocalDemoColors.current
    val grid = rememberQuantGrid()
    val name: @Composable () -> Unit = {
        Text(
            quant,
            color = colors.ink,
            style = DemoType.label,
            // "Image reader" takes a second line on a narrow sheet, where a row with no note has the room
            maxLines = if (note == null) 2 else 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
    val noteLine: @Composable () -> Unit = {
        if (note != null) {
            Text(
                note,
                color = colors.muted,
                style = DemoType.bodySmall,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
    val sizeText: @Composable (Modifier) -> Unit = { m ->
        Text(size, m, color = colors.ink, style = DemoType.label.copy(fontFeatureSettings = "tnum"), maxLines = 1)
    }
    // stacked, the note is a line of its own, reserved on every row of the list; otherwise one height holds it
    val reserved =
        if (grid.stacked && notes) with(LocalDensity.current) { DemoMeasure.quantStackedLine.toDp() } else 0.dp
    val body: @Composable () -> Unit = {
        Column(Modifier.fillMaxWidth().height(grid.rowHeight + reserved), verticalArrangement = Arrangement.Center) {
            if (grid.stacked) {
                name()
                noteLine()
                Row(verticalAlignment = Alignment.CenterVertically) {
                    sizeText(Modifier.weight(1f))
                    symbol()
                }
            } else {
                // the three columns are one line, and the note hangs under it, so they line up with and without one
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.weight(1f)) { name() }
                    sizeText(Modifier.width(grid.sizeWidth))
                    Box(Modifier.width(grid.fitWidth), contentAlignment = Alignment.CenterEnd) { symbol() }
                }
                noteLine()
            }
        }
    }
    if (flat) {
        Box(modifier.fillMaxWidth().padding(QuantPadding)) { body() }
    } else {
        Row(
            modifier
                .fillMaxWidth()
                // a file that can't be picked (on the phone) looks as Basic's size on the phone does
                .then(if (included) Modifier.alpha(DemoAlpha.DISABLED) else Modifier)
                .selectable(selected, enabled = !included, role = Role.RadioButton, onClick = onClick)
                .padding(horizontal = DemoSpacing.item),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(DemoSpacing.item),
        ) {
            RadioMark(selected, enabled = !included)
            Box(Modifier.weight(1f)) { body() }
        }
    }
}
