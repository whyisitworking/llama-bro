package com.suhel.llamabro.demo.designsystem.components

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeDown
import androidx.compose.ui.test.swipeUp
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.height
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.suhel.llamabro.demo.designsystem.foundation.DemoSize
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
 * The expandable sheet's two stops (D186): from full height with the page at its top a drag down returns it to the
 * compact height, and only from compact does a drag dismiss; a fling follows its speed; the handle and the page act
 * alike.
 */
@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "w411dp-h891dp")
class SheetStopsTest {
    @get:Rule
    val rule = createComposeRule()

    private var dismissed = false

    private val scroll get() = rule.onNodeWithTag(DsTags.SHEET_SCROLL)

    private val handle get() = rule.onNodeWithContentDescription("Drag handle")

    @Test
    fun aFastFlingBetweenTheStopsFollowsItsDirection() {
        val compact = 500.dp
        val full = 800.dp
        val threshold = 125f
        assertEquals(Stop.Compact, stopFor(full.value, compact.value, full.value, 400f, threshold))
        assertEquals(Stop.Full, stopFor(compact.value, compact.value, full.value, -400f, threshold))
        assertEquals(Stop.Compact, stopFor(700f, compact.value, full.value, 130f, threshold))
        assertEquals(Stop.Full, stopFor(520f, compact.value, full.value, -130f, threshold))
    }

    @Test
    fun aSlowDragSettlesAtTheNearerStop() {
        assertEquals(Stop.Compact, stopFor(640f, 500f, 800f, 0f, 125f))
        assertEquals(Stop.Full, stopFor(660f, 500f, 800f, 124f * -1f, 125f))
        assertEquals(Stop.Full, stopFor(650f, 500f, 800f, 0f, 125f)) // the midpoint goes to full
        assertEquals(Stop.Compact, stopFor(500f, 500f, 800f, 0f, 125f))
        assertEquals(Stop.Full, stopFor(800f, 500f, 800f, 0f, 125f))
    }

    @Test
    fun fromFullADragDownWithThePageAtItsTopReturnsToCompact() {
        val compact = openGrownSheet()
        scroll.performTouchInput { swipeDown() }
        rule.waitForIdle()
        assertAtCompact(compact)
        assertFalse("the drag dismissed the sheet", dismissed)
    }

    @Test
    fun aFastFlingDownFromFullStopsAtCompact() {
        val compact = openGrownSheet()
        scroll.performTouchInput {
            down(center)
            moveBy(Offset(0f, 120f), delayMillis = 16)
            moveBy(Offset(0f, 120f), delayMillis = 16)
            moveBy(Offset(0f, 120f), delayMillis = 16)
            up()
        }
        rule.waitForIdle()
        assertAtCompact(compact)
        assertFalse("the fling dismissed the sheet", dismissed)
    }

    @Test
    fun aDragDownFromCompactDismisses() {
        open()
        scroll.performTouchInput { swipeDown() }
        rule.waitForIdle()
        assertTrue("a drag from compact should dismiss", dismissed)
    }

    @Test
    fun aDragOnTheHandleFromFullReturnsToCompact() {
        val compact = openGrownSheet()
        handle.performTouchInput { swipeDown() }
        rule.waitForIdle()
        assertAtCompact(compact)
        assertFalse("the handle's drag dismissed the sheet", dismissed)
    }

    @Test
    fun aSmallSlowDragFromFullSettlesBackToFull() {
        val compact = openGrownSheet()
        val full = scroll.getBoundsInRoot().height
        scroll.performTouchInput {
            down(center)
            moveBy(Offset(0f, 150f))
            advanceEventTime(300)
            up()
        }
        rule.waitForIdle()
        assertEquals("it settled back to full", full.value, scroll.getBoundsInRoot().height.value, 1f)
        assertTrue(compact < full)
        assertFalse(dismissed)
    }

    @Test
    fun aSlowDragPastTheMiddleSettlesAtCompact() {
        val compact = openGrownSheet()
        val gap = scroll.getBoundsInRoot().height - compact
        scroll.performTouchInput {
            down(center)
            moveBy(Offset(0f, (gap * 0.8f).toPx()))
            advanceEventTime(300)
            up()
        }
        rule.waitForIdle()
        assertAtCompact(compact)
        assertFalse(dismissed)
    }

    @Test
    fun afterReturningToCompactAScrollGrowsItAgain() {
        val compact = openGrownSheet()
        scroll.performTouchInput { swipeDown() }
        rule.waitForIdle()
        assertAtCompact(compact)
        scroll.performTouchInput { swipeUp() }
        rule.waitForIdle()
        assertTrue("a scroll after compact grows it again", scroll.getBoundsInRoot().height > compact)
    }

    private fun assertAtCompact(compact: Dp) {
        assertEquals("back at compact", compact.value, scroll.getBoundsInRoot().height.value, 1f)
    }

    /** An expandable sheet whose page is a little taller than the compact scroll, so it grows when pulled up. */
    private fun open() {
        dismissed = false
        rule.setContent {
            DemoTheme(ThemeMode.Light) {
                DemoSheet(
                    onDismissRequest = { dismissed = true },
                    expandable = true,
                    pinned = { Box(Modifier.fillMaxWidth().height(DemoSize.button)) },
                ) {
                    Box(Modifier.fillMaxWidth().height(PAGE).testTag("page"))
                }
            }
        }
        rule.waitForIdle()
    }

    /** Opens the sheet, pulls it up to full, and returns the scroll's compact height. */
    private fun openGrownSheet(): Dp {
        open()
        val compact = scroll.getBoundsInRoot().height
        scroll.performTouchInput { swipeUp() }
        rule.waitForIdle()
        assertTrue("pulled up it is full", scroll.getBoundsInRoot().height > compact)
        return compact
    }

    private companion object {
        /** Taller than the compact scroll (560 less the foot), shorter than the full one: it fits once the sheet is full. */
        val PAGE = 620.dp
    }
}
