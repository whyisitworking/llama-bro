package com.suhel.llamabro.demo.designsystem.components

import androidx.compose.foundation.layout.height
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.input.InputModeManager
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.click
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.hasAnyDescendant
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.suhel.llamabro.demo.designsystem.foundation.DemoSpacing
import com.suhel.llamabro.demo.designsystem.foundation.DemoTheme
import com.suhel.llamabro.demo.designsystem.foundation.LocalAnimatorDurationScale
import com.suhel.llamabro.demo.designsystem.foundation.ThemeMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** Q3, D185: a row that asks in place: no dialog, the question read aloud, Cancel and the danger confirm. */
@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "w411dp-h891dp")
class ConfirmInPlaceTest {
    @get:Rule
    val rule = createComposeRule()

    private var asking by mutableStateOf(false)
    private var confirmed = 0
    private var cancelled = 0

    /** The person's last input: their finger, or a keyboard. */
    private class Input(override val inputMode: InputMode) : InputModeManager {
        override fun requestInputMode(inputMode: InputMode) = inputMode == this.inputMode
    }

    private fun show(animations: Boolean = false, fontScale: Float = 1f, input: InputMode = InputMode.Touch) {
        rule.setContent {
            val density = LocalDensity.current
            CompositionLocalProvider(
                LocalAnimatorDurationScale provides if (animations) 1f else 0f,
                LocalDensity provides Density(density.density, fontScale),
                LocalInputModeManager provides Input(input),
            ) {
                DemoTheme(ThemeMode.Light) {
                    ConfirmInPlace(
                        asking = asking,
                        question = "Delete this chat?",
                        confirm = TextAction("Delete") { confirmed++ },
                        onCancel = {
                            cancelled++
                            asking = false
                        },
                        detail = "Its messages go with it.",
                    ) { ListRow("Plant care", Modifier.height(160.dp), onClick = { asking = true }) }
                }
            }
        }
    }

    /** Long enough after the question appears that a tap isn't the second of a double tap. */
    private fun pastADoubleTap() = rule.mainClock.advanceTimeBy(DOUBLE_TAP_MILLIS)

    /**
     * Two taps where the confirm comes, on the row and then on the confirm as soon as it is there. The place is found
     * by asking and cancelling first.
     */
    private fun tapTwiceWhereTheConfirmComes() {
        asking = true
        pastADoubleTap()
        val place =
            rule
                .onNodeWithText("Delete")
                .fetchSemanticsNode()
                .boundsInRoot
                .center
        rule.onNodeWithText("Cancel").performClick()
        rule.onNodeWithText("Plant care").assertExists()
        // the clock stops at the question's first frame, which the second tap meets
        rule.mainClock.autoAdvance = false
        rule.onRoot().performTouchInput { click(place) }
        rule.mainClock.advanceTimeUntil {
            rule.onAllNodes(hasText("Delete this chat?")).fetchSemanticsNodes().isNotEmpty()
        }
        rule.onRoot().performTouchInput { click(place) }
        rule.mainClock.autoAdvance = true
        rule.waitForIdle()
    }

    @Test
    fun aDoubleTapAsksAndDoesNotConfirm() {
        show()
        tapTwiceWhereTheConfirmComes()
        assertEquals(0, confirmed)
        pastADoubleTap()
        rule.onNodeWithText("Delete").performClick()
        assertEquals("a tap after that confirms", 1, confirmed)
    }

    @Test
    fun withAnimationsADoubleTapAsksAndDoesNotConfirm() {
        show(animations = true)
        tapTwiceWhereTheConfirmComes()
        assertEquals(0, confirmed)
        pastADoubleTap()
        rule.onNodeWithText("Delete").performClick()
        assertEquals("a tap after that confirms", 1, confirmed)
    }

    @Test
    fun aScreenReadersClickConfirmsAtOnce() {
        show()
        asking = true
        rule.onNodeWithText("Delete").performSemanticsAction(SemanticsActions.OnClick)
        assertEquals(1, confirmed)
    }

    @Test
    fun atLargeTextCancelIsCentredUnderTheConfirm() {
        asking = true
        show(fontScale = 2f)
        val confirm = rule.onNodeWithText("Delete", useUnmergedTree = true).getBoundsInRoot()
        val cancel = rule.onNodeWithText("Cancel", useUnmergedTree = true).getBoundsInRoot()
        assertTrue("stacked", cancel.top > confirm.bottom)
        assertEquals(((confirm.left + confirm.right) / 2).value, ((cancel.left + cancel.right) / 2).value, 1f)
    }

    @Test
    fun theButtonsAreTwelveDpUnderTheWords() {
        asking = true
        show()
        val detail = rule.onNodeWithText("Its messages go with it.").getBoundsInRoot()
        val cancel = rule.onNode(hasText("Cancel") and hasClickAction()).getBoundsInRoot()
        assertEquals(DemoSpacing.compact.value, (cancel.top - detail.bottom).value, 1f)
    }

    @Test
    fun notAskingShowsTheContentAndNoQuestion() {
        show()
        rule.onNodeWithText("Plant care").assertExists()
        rule.onNodeWithText("Delete this chat?").assertDoesNotExist()
        rule.onNodeWithText("Delete").assertDoesNotExist()
    }

    @Test
    fun askingSwapsAtOnceToTheQuestionItsDetailCancelAndDelete() {
        show()
        asking = true
        rule.waitForIdle()
        rule.onNodeWithText("Plant care").assertDoesNotExist()
        rule.onNodeWithText("Delete this chat?").assertExists()
        rule.onNodeWithText("Its messages go with it.").assertExists()
        rule.onNodeWithText("Cancel").assertExists()
        rule.onNodeWithText("Delete").assertExists()
    }

    @Test
    fun deleteConfirmsAndCancelCancels() {
        asking = true
        show()
        pastADoubleTap()
        rule.onNodeWithText("Delete").performClick()
        assertEquals(1, confirmed)
        assertEquals(0, cancelled)
        rule.onNodeWithText("Cancel").performClick()
        assertEquals(1, cancelled)
    }

    @Test
    fun theQuestionIsAPoliteLiveRegion() {
        asking = true
        show()
        rule
            .onNodeWithText("Delete this chat?")
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.LiveRegion, LiveRegionMode.Polite))
    }

    /** A focus moved by touch takes it from what has it, as the Models search's field did. */
    @Test
    fun afterATouchTheQuestionMovesNoFocus() {
        asking = true
        show()
        rule.waitForIdle()
        rule.onNodeWithText("Delete this chat?").assertExists()
        rule.onNode(isFocused()).assertDoesNotExist()
        rule.onNodeWithText("Cancel").performClick()
        rule.waitForIdle()
        rule.onNode(isFocused()).assertDoesNotExist()
    }

    @Test
    fun afterAKeyTheQuestionTakesFocusAndCancelGivesItBackToTheContent() {
        asking = true
        show(input = InputMode.Keyboard)
        rule.waitForIdle()
        rule.onNode(isFocused() and hasText("Delete this chat?")).assertExists()
        rule.onNodeWithText("Cancel").performClick()
        rule.waitForIdle()
        rule.onNodeWithText("Plant care").assertExists()
        rule.onNode(isFocused() and hasAnyDescendant(hasText("Plant care"))).assertExists()
    }

    @Test
    fun contentShownFromTheStartIsNotGivenFocus() {
        show()
        rule.waitForIdle()
        rule.onNode(isFocused()).assertDoesNotExist()
    }

    private companion object {
        const val DOUBLE_TAP_MILLIS = 400L
    }
}
