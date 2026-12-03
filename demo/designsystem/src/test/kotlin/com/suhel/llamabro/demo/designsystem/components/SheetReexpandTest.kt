package com.suhel.llamabro.demo.designsystem.components

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * When a plain sheet whose content changed height expands to it (F118), and when it never does: a sheet that was seen
 * and is going or gone stays down (F215, the owner's recording of the chat's model switcher coming back by itself).
 */
class SheetReexpandTest {
    @Test fun anOpenSheetOrOneOpeningExpandsToItsNewContent() {
        assertTrue("open", reexpands(goingHidden = false, visible = true, shown = true))
        assertTrue("opening, not yet seen", reexpands(goingHidden = false, visible = false, shown = false))
        assertTrue("before its first show starts", reexpands(goingHidden = true, visible = false, shown = false))
    }

    @Test fun aSheetThatWasSeenAndIsGoneStaysDown() {
        assertFalse("closed by a drag", reexpands(goingHidden = true, visible = false, shown = true))
        assertFalse("sliding down", reexpands(goingHidden = true, visible = true, shown = true))
    }
}
