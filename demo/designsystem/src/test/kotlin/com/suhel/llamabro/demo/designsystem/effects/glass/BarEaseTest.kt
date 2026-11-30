package com.suhel.llamabro.demo.designsystem.effects.glass

import com.suhel.llamabro.demo.designsystem.foundation.GlassTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** A layer with a search field under its top bar fades the page under the field, as a plain bar does under itself. */
class BarEaseTest {
    private val bar = GlassTheme.Default.bar

    @Test fun aTallLayerEasesOutOverTheLengthItIsGiven() {
        val plain = 104f
        val withField = 176f
        val ease = plain * (1f - bar.hold)
        assertEquals("a plain bar is unchanged", bar.hold, bar.easedOver(plain, ease).hold, 0.001f)
        val held = withField * bar.easedOver(withField, ease).hold
        assertEquals("the same fade, from the same distance to the layer's end", ease, withField - held, 0.01f)
        assertTrue("it used to start behind the field's top edge", withField * bar.hold < held)
    }

    @Test fun withNoLengthTheGlassKeepsItsShare() {
        assertEquals(bar, bar.easedOver(176f, null))
        assertEquals("a layer shorter than its fade", bar, bar.easedOver(30f, 47f))
    }
}
