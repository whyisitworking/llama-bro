package com.suhel.llamabro.demo.designsystem.components

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.MonotonicFrameClock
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
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.height
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.suhel.llamabro.demo.designsystem.foundation.DemoSize
import com.suhel.llamabro.demo.designsystem.foundation.DemoTheme
import com.suhel.llamabro.demo.designsystem.foundation.ThemeMode
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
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

    @Test
    fun aDragBesideTheHandleFromFullReturnsToCompactNotHidden() {
        val compact = openGrownSheet()
        // a tenth of the way across the window, level with the handle: Material's own drag would hide the sheet here
        val handleLeft = handle.getBoundsInRoot().left
        handle.performTouchInput {
            val start = Offset((41.dp - handleLeft).toPx(), center.y)
            down(start)
            moveBy(Offset(0f, 120f), delayMillis = 16)
            moveBy(Offset(0f, 120f), delayMillis = 16)
            moveBy(Offset(0f, 120f), delayMillis = 16)
            up()
        }
        rule.waitForIdle()
        assertAtCompact(compact)
        assertFalse("a drag beside the handle dismissed the sheet", dismissed)
    }

    @Test
    fun aScrollGrowsTheSheetAgainAfterTheHandleTookItToCompactWithThePageStillScrolled() {
        val compact = openGrownSheet(TALL_PAGE)
        handle.performTouchInput { swipeDown() }
        rule.waitForIdle()
        assertAtCompact(compact)
        scroll.performTouchInput { swipeUp() }
        rule.waitForIdle()
        assertTrue("it grew again", scroll.getBoundsInRoot().height > compact)
    }

    @Test
    fun aRecompositionDoesNotMoveASheetHeldPartWay() {
        val stops = SheetStops(CoroutineScope(Job()), { true }, SheetHeights(100, 300))
        stops.update(SheetHeights(100, 300), 125f)
        runBlocking { stops.grow() }
        stops.drag(50f)
        assertEquals(250f, stops.heightPx.floatValue, 0f)
        stops.update(SheetHeights(100, 300), 125f)
        assertEquals("a recomposition moved the held sheet", 250f, stops.heightPx.floatValue, 0f)
        stops.drag(-50f)
        stops.update(SheetHeights(100, 400), 125f)
        assertEquals("a changed full height is followed at rest", 400f, stops.heightPx.floatValue, 0f)
    }

    @Test
    fun aSheetRestingAtCompactFollowsItsHeight() {
        val stops = SheetStops(CoroutineScope(Job()), { true }, SheetHeights(100, 300))
        stops.update(SheetHeights(80, 80), 125f)
        assertEquals(80f, stops.heightPx.floatValue, 0f)
        runBlocking { stops.grow() }
        assertFalse("a window with room for one height has one stop", stops.full.value)
    }

    @Test
    fun aSettleCancelledBeforeItReturnedLeavesNoStaleFlingFlag() {
        val idle =
            object : MonotonicFrameClock {
                override suspend fun <R> withFrameNanos(onFrame: (Long) -> R): R = awaitCancellation()
            }
        var still = true
        val scope = CoroutineScope(Job() + idle + Dispatchers.Unconfined)
        val stops = SheetStops(scope, { still }, SheetHeights(100, 300))
        stops.update(SheetHeights(100, 300), 125f)
        runBlocking {
            stops.grow()
            stops.drag(30f) // part-way, near full: a slow release settles back to full and animates
            still = false
            val first = launch(Dispatchers.Unconfined) { stops.connection.onPreFling(Velocity.Zero) }
            first.cancel()
            first.join()
            still = true
            stops.drag(-30f) // a new gesture, at full again
            stops.connection.onPreFling(Velocity.Zero)
            val left = stops.connection.onPostFling(Velocity.Zero, Velocity(0f, 500f))
            assertEquals("the sheet settled and kept the velocity from Material", 500f, left.y, 0f)
        }
    }

    private fun assertAtCompact(compact: Dp) {
        assertEquals("back at compact", compact.value, scroll.getBoundsInRoot().height.value, 1f)
    }

    /** An expandable sheet whose page is a little taller than the compact scroll, so it grows when pulled up. */
    private fun open(page: Dp = PAGE) {
        dismissed = false
        rule.setContent {
            DemoTheme(ThemeMode.Light) {
                DemoSheet(
                    onDismissRequest = { dismissed = true },
                    expandable = true,
                    pinned = { Box(Modifier.fillMaxWidth().height(DemoSize.button)) },
                ) {
                    Box(Modifier.fillMaxWidth().height(page).testTag("page"))
                }
            }
        }
        rule.waitForIdle()
    }

    /** Opens the sheet, pulls it up to full, and returns the scroll's compact height. */
    private fun openGrownSheet(page: Dp = PAGE): Dp {
        open(page)
        val compact = scroll.getBoundsInRoot().height
        scroll.performTouchInput { swipeUp() }
        rule.waitForIdle()
        assertTrue("pulled up it is full", scroll.getBoundsInRoot().height > compact)
        return compact
    }

    private companion object {
        /** Taller than the compact scroll (560 less the foot), shorter than the full one: it fits at full. */
        val PAGE = 620.dp

        /** Taller than the full scroll too: the page stays scrolled when the sheet returns to compact. */
        val TALL_PAGE = 1500.dp
    }
}
