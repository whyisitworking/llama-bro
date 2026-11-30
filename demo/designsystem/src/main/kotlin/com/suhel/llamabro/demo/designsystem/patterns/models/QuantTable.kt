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
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.suhel.llamabro.demo.designsystem.components.DemoCard
import com.suhel.llamabro.demo.designsystem.components.EdgeChip
import com.suhel.llamabro.demo.designsystem.foundation.DemoAlpha
import com.suhel.llamabro.demo.designsystem.foundation.DemoMeasure
import com.suhel.llamabro.demo.designsystem.foundation.DemoSize
import com.suhel.llamabro.demo.designsystem.foundation.DemoSpacing
import com.suhel.llamabro.demo.designsystem.foundation.DemoType
import com.suhel.llamabro.demo.designsystem.foundation.LocalDemoColors
import com.suhel.llamabro.demo.designsystem.layout.LARGE_TEXT_SCALE

private val QuantPadding = PaddingValues(horizontal = DemoSpacing.item)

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
 * One file of a model in the Advanced list: the [quant] name, its [size] and how it runs here, [fit] in the ink of
 * [level], in three aligned columns. Every row has the same height, whatever it holds. [selected] outlines it;
 * [edgeLabel] puts "Recommended" beside the quant's name. An [included] row (the image reader, a file already on the
 * phone) can't be picked and is not outlined. [note] ("Recommended", "On phone") is a word under the quant instead of
 * a chip beside it; [notes] reserves its line on every row of a list, so the rows stay one height.
 */
@Composable
fun QuantRow(
    quant: String,
    size: String,
    fit: String,
    level: FitLevel,
    selected: Boolean,
    modifier: Modifier = Modifier,
    included: Boolean = false,
    edgeLabel: String? = null,
    onClick: () -> Unit = {},
) = QuantRow(quant, size, selected, modifier, included, edgeLabel, onClick, symbol = { FitText(fit, level) })

/**
 * As the [QuantRow] with words, with a [symbol] (such as a [FitSymbol]) in the fit's column instead. The quant is plain
 * label text, not a pill (a pill is a state's). The quant, the size and the symbol are centred on one line, with or
 * without a note under it. A [flat] row has no card edge: a fact under the list (the image reader, "Included"), not a
 * choice.
 */
@Composable
fun QuantRow(
    quant: String,
    size: String,
    selected: Boolean,
    modifier: Modifier = Modifier,
    included: Boolean = false,
    edgeLabel: String? = null,
    onClick: () -> Unit = {},
    note: String? = null,
    notes: Boolean = note != null,
    flat: Boolean = false,
    symbol: @Composable () -> Unit,
) {
    val colors = LocalDemoColors.current
    val grid = rememberQuantGrid()
    val chips: @Composable () -> Unit = {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(DemoSpacing.block),
        ) {
            Text(quant, color = colors.ink, style = DemoType.label, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (edgeLabel != null) EdgeChip(edgeLabel)
        }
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
                chips()
                noteLine()
                Row(verticalAlignment = Alignment.CenterVertically) {
                    sizeText(Modifier.weight(1f))
                    symbol()
                }
            } else {
                // the three columns are one line, and the note hangs under it, so they line up with and without one
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.weight(1f)) { chips() }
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
        DemoCard(
            // a file that can't be picked (on the phone) looks as Basic's size on the phone does
            modifier = modifier.fillMaxWidth().then(if (included) Modifier.alpha(DemoAlpha.DISABLED) else Modifier),
            selected = selected,
            onClick = if (included) null else onClick,
            contentPadding = QuantPadding,
        ) { body() }
    }
}
