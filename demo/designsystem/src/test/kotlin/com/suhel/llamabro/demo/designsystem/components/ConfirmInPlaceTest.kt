package com.suhel.llamabro.demo.designsystem.components

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.hasAnyDescendant
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.suhel.llamabro.demo.designsystem.foundation.DemoTheme
import com.suhel.llamabro.demo.designsystem.foundation.LocalAnimatorDurationScale
import com.suhel.llamabro.demo.designsystem.foundation.ThemeMode
import org.junit.Assert.assertEquals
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

    private fun show() {
        rule.setContent {
            CompositionLocalProvider(LocalAnimatorDurationScale provides 0f) {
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
                    ) { ListRow("Plant care") }
                }
            }
        }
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

    @Test
    fun theQuestionTakesFocusAndCancelGivesItBackToTheContent() {
        asking = true
        show()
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
}
