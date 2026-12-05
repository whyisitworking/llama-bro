package com.suhel.llamabro.demo.ui.chat

import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.suhel.llamabro.demo.data.AppLayout
import com.suhel.llamabro.demo.designsystem.foundation.DemoTheme
import com.suhel.llamabro.demo.designsystem.foundation.ThemeMode
import com.suhel.llamabro.demo.text.asUiText
import com.suhel.llamabro.demo.text.english
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** The plain line above the message bar: the photo picker's can be closed, and no other line is closed for it. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35], qualifiers = "w360dp-h800dp")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ProblemLineTest {
    @get:Rule val rule = createComposeRule()

    private val problem = ProblemLine()

    private fun show() {
        val bar = ChatBar(ChatPreviewData.header("Qwen3.5 0.8B"), "", waking = false)
        rule.setContent {
            val shown by problem.shown.collectAsState()
            DemoTheme(ThemeMode.Light) {
                ChatContent(
                    ChatScreenState(bar, emptyList(), false, ChatBottom(false, shown, null)),
                    ChatLive({ null }, { ComposerDraft() }, { ChatPreviewData.composerIdle }, { null }),
                    ChatScreenActions(onDismissProblem = problem::dismiss),
                    AppLayout.Sidebar,
                    MessageStyle.Open,
                )
            }
        }
    }

    @Test fun theMissingPhotoPickersLineClosesAndComesBackWhenItIsTriedAgain() {
        problem.photoPickerMissing()
        show()
        rule.onNodeWithText(NO_PICKER).assertIsDisplayed()
        rule.onNodeWithContentDescription("Dismiss").performClick()
        rule.waitForIdle()
        rule.onNodeWithText(NO_PICKER).assertDoesNotExist()
        assertNull(problem.shown.value)

        problem.photoPickerMissing()
        rule.waitForIdle()
        rule.onNodeWithText(NO_PICKER).assertIsDisplayed()
    }

    @Test fun anotherProblemHasNoCloseButton() {
        problem.show(OTHER.asUiText())
        show()
        rule.onNodeWithText(OTHER).assertIsDisplayed()
        rule.onNodeWithContentDescription("Dismiss").assertDoesNotExist()
    }

    @Test fun closingLeavesALineThatTookItsPlace() {
        problem.photoPickerMissing()
        problem.show(OTHER.asUiText())
        problem.dismiss()
        assertEquals(
            OTHER,
            problem.shown.value
                ?.line
                ?.english,
        )
    }

    private companion object {
        const val NO_PICKER = "This phone has no photo picker."
        const val OTHER = "That photo couldn't be opened."
    }
}
