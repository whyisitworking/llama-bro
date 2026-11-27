package com.suhel.llamabro.demo.designsystem.effects.glass

import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.unit.Density
import com.suhel.llamabro.demo.designsystem.foundation.BarGlass

/** The most pieces of glass a bar draws in its own passes (D154): a bar's chips and panels, with room to spare. */
internal const val MAX_BAR_GLASS = 8

/** What a bar's blur is drawn for: its [edge], its layer's [size] (reduced [scale] times), [style], [tint], [glass]. */
@Immutable
internal class BarPass(
    val edge: Edge,
    val size: Size,
    val style: BarGlass,
    val tint: Color,
    val scale: Float,
    val glass: List<BarLens>,
)

/**
 * A piece of glass as the bar's shader draws it (D154), in the bar's layer's pixels: its [rect], [corner] radius,
 * the lens's [bezel], [refraction] and [dispersion], its blur's [reach] (twice the blur, a Gaussian's sigma, as
 * Android's blur takes it), [veil], and its inside's [dome] and [vibrancy] (D177).
 */
internal class BarLens(
    val rect: Rect,
    val corner: Float,
    val bezel: Float,
    val refraction: Float,
    val dispersion: Float,
    val reach: Float,
    val veil: Float,
    val dome: Float,
    val vibrancy: Float,
)

/** This shape as a bar at [bar] on the screen, drawn [scale] times smaller, draws it. */
internal fun MergedShape.onBar(bar: Offset, scale: Float, density: Density): BarLens =
    with(density) {
        val at = rect.translate(-bar)
        BarLens(
            rect = Rect(at.left / scale, at.top / scale, at.right / scale, at.bottom / scale),
            corner = corner / scale,
            bezel = minOf(style.bezel.toPx(), corner) / scale,
            refraction = style.refraction.toPx() * bend / scale,
            dispersion = style.dispersion,
            reach = 2f * style.blur.toPx() / scale,
            veil = style.veil,
            dome = style.dome,
            vibrancy = style.vibrancy,
        )
    }
