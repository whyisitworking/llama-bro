package com.suhel.llamabro.demo.designsystem.components

import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeLeft
import androidx.compose.ui.test.swipeRight
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.suhel.llamabro.demo.designsystem.foundation.DemoTheme
import com.suhel.llamabro.demo.designsystem.foundation.ThemeMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/**
 * The drawer's swipe: a page that turns [DemoDrawer]'s gestures off is not opened by a drag, one that leaves them on
 * is; an open drawer is still closed by a drag.
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35], qualifiers = "w411dp-h891dp")
class DemoDrawerGesturesTest {
    @get:Rule val rule = createComposeRule()

    private var open by mutableStateOf(false)

    private fun show(gestures: Boolean, startOpen: Boolean = false) {
        open = startOpen
        rule.setContent {
            DemoTheme(ThemeMode.Light) {
                DemoDrawer(
                    open = open,
                    onOpenChange = { open = it },
                    drawerContent = { Text("Menu") },
                    gesturesEnabled = gestures,
                ) {
                    Text("Page", Modifier.testTag("page"))
                }
            }
        }
    }

    @Test fun aDragOpensTheDrawerWhileGesturesAreOn() {
        show(gestures = true)
        rule.onNodeWithTag("page").performTouchInput { swipeRight() }
        rule.waitForIdle()
        assertTrue(open)
        assertEquals(1, rule.onAllNodesWithText("Menu").fetchSemanticsNodes().size)
    }

    @Test fun aDragDoesNotOpenTheDrawerWhileGesturesAreOff() {
        show(gestures = false)
        rule.onNodeWithTag("page").performTouchInput { swipeRight() }
        rule.waitForIdle()
        assertFalse(open)
        assertEquals(0, rule.onAllNodesWithText("Menu").fetchSemanticsNodes().size)
    }

    @Test fun aDragClosesAnOpenDrawerWhileGesturesAreOff() {
        show(gestures = false, startOpen = true)
        rule.waitForIdle()
        rule.onNodeWithTag("page").performTouchInput { swipeLeft() }
        rule.waitForIdle()
        assertFalse(open)
    }
}
