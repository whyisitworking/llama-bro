package com.suhel.llamabro.demo.designsystem.components

import androidx.compose.ui.graphics.Color
import com.suhel.llamabro.demo.designsystem.foundation.DarkDemoColors
import com.suhel.llamabro.demo.designsystem.foundation.LightDemoColors
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.pow

/** S23, D183: the segmented button's labels read on their fills at 4.5:1 (WCAG 1.4.3), in both themes. */
class SegmentContrastTest {
    @Test
    fun bothLabelsReadOnTheirFillsInBothThemesOnAScreenAndOnASheet() {
        for ((name, c) in listOf("light" to LightDemoColors, "dark" to DarkDemoColors)) {
            for (onSheet in listOf(false, true)) {
                val s = segmentColors(c, onSheet)
                assertTrue("$name sheet=$onSheet chosen label", contrast(s.onChosen, s.chosen) >= 4.5)
                assertTrue("$name sheet=$onSheet unchosen label", contrast(s.unchosen, s.track) >= 4.5)
            }
        }
    }

    private fun contrast(a: Color, b: Color): Double {
        val (hi, lo) = listOf(luminance(a), luminance(b)).sortedDescending()
        return (hi + 0.05) / (lo + 0.05)
    }

    private fun luminance(c: Color): Double {
        fun lin(v: Float): Double =
            v.toDouble().let {
                if (it <=
                    0.03928
                ) {
                    it / 12.92
                } else {
                    ((it + 0.055) / 1.055).pow(2.4)
                }
            }
        return 0.2126 * lin(c.red) + 0.7152 * lin(c.green) + 0.0722 * lin(c.blue)
    }
}
