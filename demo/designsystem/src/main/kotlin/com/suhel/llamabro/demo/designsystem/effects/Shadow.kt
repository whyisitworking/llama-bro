package com.suhel.llamabro.demo.designsystem.effects

import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import com.suhel.llamabro.demo.designsystem.foundation.DemoColors
import com.suhel.llamabro.demo.designsystem.foundation.DemoElevation
import com.suhel.llamabro.demo.designsystem.foundation.DemoShadow

/**
 * A soft shadow of [shadow] (default [DemoElevation.soft]: 2 dp, black at 5% in light and 35% in dark), never a tonal
 * tint. The floating pieces (composer, FAB, drawer) name their own.
 */
internal fun Modifier.softShadow(shape: Shape, colors: DemoColors, shadow: DemoShadow = DemoElevation.soft): Modifier {
    // a shadow's tint is its darkness, not a colour of the palette
    @Suppress("DemoRawColour")
    val tint = Color.Black.copy(alpha = if (colors.isDark) DemoElevation.DARK_ALPHA else shadow.lightAlpha)
    return shadow(elevation = shadow.elevation, shape = shape, clip = false, ambientColor = tint, spotColor = tint)
}
