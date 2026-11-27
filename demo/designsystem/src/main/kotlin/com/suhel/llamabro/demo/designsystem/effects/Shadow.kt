package com.suhel.llamabro.demo.designsystem.effects

import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.unit.Dp
import com.suhel.llamabro.demo.designsystem.foundation.DemoColors
import com.suhel.llamabro.demo.designsystem.foundation.DemoSize

/**
 * The soft shadow: 2 dp, black at 5% in light and 35% in dark, never a tonal tint. [elevation] and
 * [lightAlpha] raise it for the floating pieces (composer, FAB), as the design does.
 */
internal fun Modifier.softShadow(
    shape: Shape,
    colors: DemoColors,
    elevation: Dp = DemoSize.elevationSoft,
    lightAlpha: Float = 0.05f,
): Modifier {
    // a shadow's tint is its darkness, not a colour of the palette
    @Suppress("DemoRawColour")
    val tint = Color.Black.copy(alpha = if (colors.isDark) 0.35f else lightAlpha)
    return shadow(elevation = elevation, shape = shape, clip = false, ambientColor = tint, spotColor = tint)
}
