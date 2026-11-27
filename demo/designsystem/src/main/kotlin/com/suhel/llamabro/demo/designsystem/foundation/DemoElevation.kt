package com.suhel.llamabro.demo.designsystem.foundation

import androidx.compose.runtime.Immutable
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * A shadow: how far a thing sits off the page and how dark its shadow is in light (dark is always
 * [DemoElevation.DARK_ALPHA]). The tint is a darkness, never a colour of the palette.
 */
@Immutable
class DemoShadow internal constructor(val elevation: Dp, val lightAlpha: Float)

/** The shadows of the design system (D179): every `softShadow` names one, so no component carries a number. */
object DemoElevation {
    /** A shadow's darkness in the dark theme, whatever its elevation. */
    const val DARK_ALPHA = 0.35f

    /** A card, a field, a bubble: 2 dp, black at 5% in light. */
    val soft = DemoShadow(2.dp, 0.05f)

    /** The composer, floating over the page. */
    val composer = DemoShadow(6.dp, 0.08f)

    /** The floating action button's fallback, when it has no glass. */
    val fab = DemoShadow(6.dp, 0.18f)

    /** The navigation drawer's panel. */
    val drawer = DemoShadow(6.dp, 0.05f)
}
