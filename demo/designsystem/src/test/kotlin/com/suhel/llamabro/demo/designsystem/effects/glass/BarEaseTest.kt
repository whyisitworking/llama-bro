package com.suhel.llamabro.demo.designsystem.effects.glass

import com.suhel.llamabro.demo.designsystem.foundation.DemoSize
import com.suhel.llamabro.demo.designsystem.foundation.GlassTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * A layer with a search field under its top bar keeps the page soft just under the field. That the list is sharp where
 * it rests is the app's Models goldens' to show.
 */
class BarEaseTest {
    private val bar = GlassTheme.Default.bar
    private val ease = DemoSize.headerFade.value + bar.fade.value

    /** The blur in dp, [y] dp down a layer [height] dp tall: D175's curve, as the shader draws it. */
    private fun blurAt(y: Float, height: Float, hold: Float): Float {
        val t = ((y / height - hold) / (1f - hold)).coerceIn(0f, 1f)
        return bar.blurAt(1f - t * t * (3f - 2f * t)) * bar.blur.value
    }

    /** The bar (64), the field (56), the gap under it (16) and the fade band, under status bars of any height. */
    @Test fun aLineUnderTheFieldIsSoftWhateverTheStatusBar() {
        for (statusBar in listOf(0f, 24f, 48f)) {
            val field = statusBar + 64f + 56f
            val rest = field + 16f
            val height = rest + bar.fade.value
            val hold = bar.easedOver(height, ease).hold
            val under = field + 6f
            assertTrue("softer than the share alone", blurAt(under, height, hold) > 2 * blurAt(under, height, bar.hold))
            val start = height * hold
            assertEquals("from the same place over the list", DemoSize.headerFade.value, rest - start, 0.01f)
        }
    }

    @Test fun aLongerHoldOrNoLengthIsTheGlasssOwn() {
        assertEquals(bar, bar.easedOver(176f, null))
        assertEquals("a layer shorter than its fade", bar, bar.easedOver(30f, ease))
        val held = bar.copy(hold = 0.95f)
        assertEquals("the person's own longer hold", held, held.easedOver(176f, ease))
    }
}
