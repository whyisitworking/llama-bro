package com.suhel.llamabro.demo.designsystem.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import com.suhel.llamabro.demo.designsystem.foundation.DemoColors
import com.suhel.llamabro.demo.designsystem.foundation.DemoShapes
import com.suhel.llamabro.demo.designsystem.foundation.DemoSize
import com.suhel.llamabro.demo.designsystem.foundation.DemoSpacing
import com.suhel.llamabro.demo.designsystem.foundation.DemoType
import com.suhel.llamabro.demo.designsystem.foundation.LocalDemoColors
import com.suhel.llamabro.demo.designsystem.layout.isLargeText

/**
 * The fills of a [SegmentedButton]: its [track], the chosen segment's [chosen] fill and the [onChosen] label on it,
 * and the [unchosen] label on the track.
 */
@Immutable
internal class SegmentColors(val track: Color, val chosen: Color, val onChosen: Color, val unchosen: Color)

/**
 * The chosen segment is filled with the accent and its label is [DemoColors.onAccent] (D183): a fill, not a shadow or
 * an outline, says which is chosen, at the contrast of the primary button. In dark the track is the surface, like the
 * cards around it: the canvas would vanish into the page. On a sheet, whose background is the surface, the track is
 * the canvas.
 */
internal fun segmentColors(colors: DemoColors, onSheet: Boolean): SegmentColors =
    SegmentColors(
        track =
            when {
                onSheet -> colors.canvas
                colors.isDark -> colors.surface
                else -> colors.hairline
            },
        chosen = colors.accent,
        onChosen = colors.onAccent,
        unchosen = colors.muted,
    )

/**
 * Two to four short peers side by side ("Basic" / "Advanced"; Material's single-choice segmented button, D183): the
 * chosen segment filled with the accent, the rest quiet on the track. Each segment is a radio button to a screen
 * reader. More than four, or words that don't fit, are [ChoiceChips].
 */
@Composable
fun SegmentedButton(options: List<String>, selected: Int, onSelect: (Int) -> Unit, modifier: Modifier = Modifier) {
    require(options.size in 2..4) { "A segmented button has 2 to 4 segments, not ${options.size}" }
    val colors = LocalDemoColors.current
    val segment = segmentColors(colors, LocalOnSheet.current)
    val large = isLargeText()
    Row(
        modifier
            // every segment the height of the tallest, so a wrapped label leaves the chosen one whole
            .height(IntrinsicSize.Min)
            // segments are 40 dp in a 4 dp inset: a 48 dp control; the track's corner is the segment's plus the inset
            .clip(DemoShapes.card)
            .background(segment.track)
            .padding(DemoSpacing.inline)
            .selectableGroup(),
    ) {
        options.forEachIndexed { index, option ->
            val on = index == selected
            val shape = DemoShapes.chip
            Box(
                Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .heightIn(min = DemoSize.control)
                    .clip(shape)
                    .background(if (on) segment.chosen else Color.Transparent)
                    .selectable(selected = on, role = Role.RadioButton, onClick = { onSelect(index) })
                    .padding(horizontal = DemoSpacing.block),
                contentAlignment = Alignment.Center,
            ) {
                // at large font a label wraps ("Not / thinking") rather than lose its end
                Text(
                    option,
                    color = if (on) segment.onChosen else segment.unchosen,
                    style = DemoType.label,
                    textAlign = TextAlign.Center,
                    maxLines = if (large) 2 else 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}
