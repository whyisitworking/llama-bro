package com.suhel.llamabro.demo.designsystem.effects

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.suhel.llamabro.demo.designsystem.foundation.DemoMotion
import com.suhel.llamabro.demo.designsystem.foundation.DemoTheme
import com.suhel.llamabro.demo.designsystem.foundation.LocalAnimatorDurationScale
import com.suhel.llamabro.demo.designsystem.foundation.ThemeMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** A message just sent rises from the bar once, and lands where it belongs (D253); still with animations off. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35], qualifiers = "w360dp-h640dp")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class RiseFromBarTest {
    @get:Rule val rule = createComposeRule()

    private var landed = 0

    private fun show(rising: Boolean, scale: Float) {
        rule.mainClock.autoAdvance = false
        rule.setContent {
            CompositionLocalProvider(LocalAnimatorDurationScale provides scale) {
                DemoTheme(ThemeMode.Light) {
                    Box(Modifier.size(200.dp)) {
                        Box(Modifier.riseFromBar(rising) { landed++ }.size(80.dp).testTag("sent"))
                    }
                }
            }
        }
    }

    private fun top() =
        rule
            .onNodeWithTag("sent")
            .getBoundsInRoot()
            .top.value

    @Test fun aSentMessageStartsLowerAndLandsInItsPlaceOnce() {
        show(rising = true, scale = 1f)
        rule.mainClock.advanceTimeBy(FRAME)
        assertTrue("it starts below its place: ${top()}", top() > 1f)
        rule.mainClock.advanceTimeBy(DemoMotion.ENTER_MILLIS + 4 * FRAME)
        rule.waitForIdle()
        assertEquals("it lands in its place", 0f, top(), 0.5f)
        assertEquals(1, landed)
    }

    @Test fun withAnimationsOffItIsInPlaceAtOnce() {
        show(rising = true, scale = 0f)
        rule.mainClock.advanceTimeBy(FRAME)
        assertEquals(0f, top(), 0.5f)
    }

    @Test fun aMessageNotRisingIsInPlace() {
        show(rising = false, scale = 1f)
        rule.mainClock.advanceTimeBy(FRAME)
        assertEquals(0f, top(), 0.5f)
        assertEquals(0, landed)
    }

    private companion object {
        const val FRAME = 16L
    }
}
