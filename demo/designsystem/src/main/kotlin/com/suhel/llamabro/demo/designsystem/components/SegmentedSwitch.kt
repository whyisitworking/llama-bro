package com.suhel.llamabro.demo.designsystem.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import com.suhel.llamabro.demo.designsystem.effects.softShadow
import com.suhel.llamabro.demo.designsystem.foundation.DemoColors
import com.suhel.llamabro.demo.designsystem.foundation.DemoShapes
import com.suhel.llamabro.demo.designsystem.foundation.DemoSize
import com.suhel.llamabro.demo.designsystem.foundation.DemoSpacing
import com.suhel.llamabro.demo.designsystem.foundation.DemoType
import com.suhel.llamabro.demo.designsystem.foundation.LocalDemoColors
import com.suhel.llamabro.demo.designsystem.layout.isLargeText

/** The fills of a [SegmentedSwitch]: its [track], the chosen segment's [raised] fill and that segment's [edge]. */
@Immutable
internal class SegmentColors(val track: Color, val raised: Color, val edge: Color)

/**
 * The chosen segment is raised, lighter than the track in either theme (white on the hairline in light; the hairline on
 * the surface in dark). In dark the track is the surface, like the cards around it: the canvas would vanish into the
 * page. On a sheet, whose background is the surface, the track is the canvas. A raised fill alone is near-white on
 * near-white, so the chosen segment also has an edge in the accent, which holds 3:1 on the track
 * and the fill in both themes, a control's boundary (WCAG 1.4.11). The edge is a selected card's outline, the same
 * width and tone on the segment's own shape (D125), so "Basic" chosen and "Recommended" chosen read as one signal.
 */
internal fun segmentColors(colors: DemoColors, onSheet: Boolean): SegmentColors =
    SegmentColors(
        track =
            when {
                onSheet -> colors.canvas
                colors.isDark -> colors.surface
                else -> colors.hairline
            },
        raised = if (colors.isDark) colors.hairline else colors.surface,
        edge = colors.accent,
    )

/** Two or three exclusive options side by side ("Basic" / "Advanced"): the chosen one raised and edged on the track. */
@Composable
fun SegmentedSwitch(
    options: List<String>,
    selected: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
    quiet: Boolean = false,
) {
    val colors = LocalDemoColors.current
    val segment = segmentColors(colors, LocalOnSheet.current)
    val large = isLargeText()
    Row(
        modifier
            // every segment the height of the tallest, so a wrapped label leaves the raised one whole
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
                    .then(
                        if (on) {
                            Modifier
                                .softShadow(shape, colors)
                                .background(segment.raised, shape)
                                .border(DemoSize.selectedStroke, segment.edge, shape)
                        } else {
                            Modifier.background(Color.Transparent)
                        },
                    ).clip(shape)
                    .selectable(selected = on, role = Role.Tab, onClick = { onSelect(index) })
                    .padding(horizontal = DemoSpacing.block),
                contentAlignment = Alignment.Center,
            ) {
                // at large font a label wraps ("Not / thinking") rather than lose its end
                Text(
                    option,
                    color = if (on) colors.ink else colors.muted,
                    // quiet (D123): only the chosen segment keeps the label's weight, the one emphasis on the card
                    style = if (quiet && !on) DemoType.bodyMedium else DemoType.label,
                    textAlign = TextAlign.Center,
                    maxLines = if (large) 2 else 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}
