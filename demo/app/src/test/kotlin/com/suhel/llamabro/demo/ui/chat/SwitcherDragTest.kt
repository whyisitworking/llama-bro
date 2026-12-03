package com.suhel.llamabro.demo.ui.chat

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performTouchInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.suhel.llamabro.DeviceKind
import com.suhel.llamabro.demo.designsystem.foundation.DemoTheme
import com.suhel.llamabro.demo.designsystem.foundation.ThemeMode
import com.suhel.llamabro.demo.models.DeviceFacts
import com.suhel.llamabro.demo.models.LibraryModel
import com.suhel.llamabro.hub.HfModel
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** The owner's report: the chat's model switcher shook up and down under a finger dragging it down, and didn't slide. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35], qualifiers = "w411dp-h891dp")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class SwitcherDragTest {
    @get:Rule val rule = createComposeRule()

    private val library =
        (1..4).map {
            LibraryModel(HfModel.parse("unsloth/Model$it-GGUF:Q4_K_M"), "Model $it", it * 600_000_000L, null, it == 2)
        }

    private fun show() {
        rule.setContent {
            DemoTheme(ThemeMode.Light) {
                ModelSwitcherSheet(
                    library,
                    current = library.first().key,
                    facts = DeviceFacts(budgetBytes = 6L shl 30, chip = DeviceKind.Cpu),
                    onSwitch = {},
                    onUseForNewChats = {},
                    onInfo = {},
                    onGetMore = {},
                    onDismiss = {},
                )
            }
        }
        rule.waitForIdle()
    }

    private val handle get() = rule.onNodeWithContentDescription("Drag handle")

    @Test fun aSlowDragDownOnARowFollowsTheFinger() {
        show()
        assertFollows(rule.onNode(hasText("Model 3") and hasAnyAncestor(hasTestTag("switcher"))))
    }

    @Test fun aSlowDragDownOnTheHandleFollowsTheFinger() {
        show()
        assertFollows(handle)
    }

    /** Drags [from] down a step a frame and reads the sheet's top after each: down with the finger, never back up. */
    private fun assertFollows(from: SemanticsNodeInteraction) {
        val tops = mutableListOf(handle.getBoundsInRoot().top.value)
        rule.mainClock.autoAdvance = false
        from.performTouchInput { down(center) }
        repeat(STEPS) {
            from.performTouchInput { moveBy(Offset(0f, STEP_PX), delayMillis = FRAME_MILLIS) }
            rule.mainClock.advanceTimeBy(FRAME_MILLIS)
            tops += handle.getBoundsInRoot().top.value
        }
        from.performTouchInput { cancel() }
        rule.mainClock.autoAdvance = true
        val backs = tops.zipWithNext().filter { (before, after) -> after < before - 0.5f }
        assertTrue("the top went back up while the finger went down: $tops", backs.isEmpty())
        assertTrue("the top didn't follow the finger: $tops", tops.last() > tops.first() + 20f)
    }

    private companion object {
        const val STEPS = 12
        const val STEP_PX = 24f
        const val FRAME_MILLIS = 16L
    }
}
