package com.suhel.llamabro.demo.designsystem

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.Text
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertIsNotDisplayed
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeDown
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.suhel.llamabro.demo.designsystem.components.DemoSheet
import com.suhel.llamabro.demo.designsystem.foundation.DemoTheme
import com.suhel.llamabro.demo.designsystem.foundation.ThemeMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * A plain sheet taller than the window, as the chat's model switcher with several models is, dragged down slowly on a
 * device with a status bar: its top follows the finger and never goes back up. The owner saw it shake instead.
 */
@RunWith(AndroidJUnit4::class)
class TallSheetDragTest {
    @get:Rule val rule = createComposeRule()

    @Test fun aSlowDragDownOnATallSheetFollowsTheFinger() {
        rule.setContent {
            DemoTheme(ThemeMode.Light) {
                DemoSheet(onDismissRequest = {}) {
                    Text("Models")
                    repeat(ROWS) { Box(Modifier.fillMaxWidth().height(72.dp).testTag("row$it")) }
                }
            }
        }
        rule.waitForIdle()
        val handle = rule.onNodeWithContentDescription("Drag handle")
        val row = rule.onNodeWithTag("row1")
        val tops = mutableListOf(handle.getBoundsInRoot().top.value)
        rule.mainClock.autoAdvance = false
        row.performTouchInput { down(center) }
        repeat(STEPS) {
            row.performTouchInput { moveBy(Offset(0f, STEP_PX), delayMillis = FRAME_MILLIS) }
            rule.mainClock.advanceTimeBy(FRAME_MILLIS)
            tops += handle.getBoundsInRoot().top.value
        }
        row.performTouchInput { cancel() }
        rule.mainClock.autoAdvance = true
        val backs = tops.zipWithNext().filter { (before, after) -> after < before - 0.5f }
        assertTrue("the top went back up while the finger went down: $tops", backs.isEmpty())
        assertTrue("the top didn't follow the finger: $tops", tops.last() > tops.first() + 20f)
    }

    /** The owner's recording: dragged down and let go, the switcher slid away, then came back up by itself (F215). */
    @Test fun aTallSheetDraggedDownAndLetGoClosesAndStaysClosed() {
        var dismissed = 0
        rule.setContent {
            DemoTheme(ThemeMode.Light) {
                DemoSheet(onDismissRequest = { dismissed++ }) {
                    Text("Models")
                    repeat(ROWS) { Box(Modifier.fillMaxWidth().height(72.dp).testTag("row$it")) }
                }
            }
        }
        rule.waitForIdle()
        rule.onNodeWithTag("row1").performTouchInput { swipeDown(durationMillis = 300) }
        rule.waitForIdle()
        rule.mainClock.advanceTimeBy(SETTLE_MILLIS)
        rule.waitForIdle()
        assertEquals("the sheet asked to close once", 1, dismissed)
        // the sheet's window stays while its caller still shows it; the sheet itself must stay down
        rule.onNodeWithContentDescription("Drag handle").assertIsNotDisplayed()
    }

    private companion object {
        const val SETTLE_MILLIS = 2_000L
        const val ROWS = 14
        const val STEPS = 16
        const val STEP_PX = 30f
        const val FRAME_MILLIS = 16L
    }
}
