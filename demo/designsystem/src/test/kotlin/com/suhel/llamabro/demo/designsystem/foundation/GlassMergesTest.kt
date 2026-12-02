package com.suhel.llamabro.demo.designsystem.foundation

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Which phones' bars draw the glass on them (D154). */
class GlassMergesTest {
    @Test fun onlyALightPhoneMerges() {
        assertFalse(GlassTheme.Default.merges(GlassTier.Full))
        assertTrue(GlassTheme.Default.merges(GlassTier.Light))
    }
}
