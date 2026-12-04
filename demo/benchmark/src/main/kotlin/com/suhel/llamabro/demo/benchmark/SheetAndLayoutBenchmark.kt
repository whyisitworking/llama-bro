package com.suhel.llamabro.demo.benchmark

import androidx.benchmark.macro.FrameTimingMetric
import androidx.benchmark.macro.junit4.MacrobenchmarkRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.uiautomator.By
import androidx.test.uiautomator.Direction
import androidx.test.uiautomator.StaleObjectException
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.UiObject2
import androidx.test.uiautomator.Until
import org.junit.BeforeClass
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The model sheet choosing between two of its sizes, and opened and closed; the layout switching between Sidebar and
 * Chat list.
 */
@RunWith(AndroidJUnit4::class)
class SheetAndLayoutBenchmark {
    @get:Rule val rule = MacrobenchmarkRule()

    /**
     * Two sizes chosen in turn in the model sheet's one list (D252): the selection, its row's mark and the button's
     * time change with each. It replaced switching between Basic and Advanced, which D252 removed, under the same
     * budget.
     */
    @Test fun switchTheSizeInTheModelSheet() =
        rule.measureWarm(
            metrics = listOf(FrameTimingMetric()),
            ready = {
                openAModelSheet()
                device.bringTwoSizesIntoView()
            },
        ) {
            repeat(SWITCHES) {
                for (index in 0..1) {
                    device.findObjects(By.res(SIZE_ROW))[index].click()
                    device.waitForIdle()
                }
            }
        }

    /** The model sheet opened and slid away: with glass sheets (D176), the page under it is drawn again each frame. */
    @Test fun openAndCloseTheModelSheet() =
        rule.measureWarm(
            metrics = listOf(FrameTimingMetric()),
            ready = {
                device.findObject(By.text("Models")).click()
            },
        ) {
            repeat(OPENINGS) {
                openTheSuggestedModel()
                device.pressBack()
                check(device.wait(Until.gone(By.res(SIZE_ROW)), WAIT)) { "the model sheet never closed" }
                device.waitForIdle()
            }
        }

    @Test fun switchTheLayoutBackAndForth() =
        rule.measureWarm(
            metrics = listOf(FrameTimingMetric()),
            ready = {
                device.findObject(By.text("Settings")).click()
                device.wait(Until.hasObject(By.text("Appearance")), WAIT)
                device.findObject(By.text("Appearance")).click()
                device.wait(Until.hasObject(By.res("layout_sidebar")), WAIT)
            },
        ) {
            repeat(SWITCHES) {
                device.clickWhenReady("layout_sidebar")
                device.waitForIdle()
                device.clickWhenReady("layout_chat_list")
                device.waitForIdle()
            }
        }

    companion object {
        @JvmStatic @BeforeClass
        fun seed() = seedTheApp()

        /**
         * Scrolls the sheet until its first two rows of sizes are whole on screen and above its pinned foot, so a tap
         * never lands on the foot's Download; the sheet grows to full on the way (D186), before anything is measured.
         */
        private fun UiDevice.bringTwoSizesIntoView() {
            repeat(SCROLLS) {
                val rows = findObjects(By.res(SIZE_ROW))
                val footTop = findObject(By.res(SHEET_FOOT))?.visibleBounds?.top ?: Int.MAX_VALUE
                val full = rows.maxOfOrNull { row -> row.visibleBounds.height() } ?: 0

                fun whole(row: UiObject2) = row.visibleBounds.height() >= full && row.visibleBounds.bottom <= footTop
                if (rows.size >= 2 && rows.take(2).all(::whole)) return
                findObject(By.res(SHEET_SCROLL)).scroll(Direction.DOWN, SCROLL_SHARE)
                waitForIdle()
            }
            error("two sizes never showed whole in the model sheet")
        }

        /** A layout switch rebuilds the screen, so a node found a moment ago can be gone: find it again, then click. */
        private fun UiDevice.clickWhenReady(resourceId: String) {
            repeat(CLICK_ATTEMPTS) {
                try {
                    wait(Until.findObject(By.res(resourceId)), WAIT)?.click() ?: return@repeat
                    return
                } catch (_: StaleObjectException) {
                    waitForIdle()
                }
            }
            error("Could not click $resourceId")
        }

        private const val OPENINGS = 5
        private const val CLICK_ATTEMPTS = 3
        private const val SWITCHES = 10
        private const val SCROLLS = 6
        private const val SCROLL_SHARE = 0.3f
        private const val SHEET_SCROLL = "ds_sheet_scroll"
        private const val SHEET_FOOT = "ds_sheet_foot"
        private const val WAIT = 10_000L
    }
}
