package com.suhel.llamabro.demo.ui.shell

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextReplacement
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.suhel.llamabro.demo.designsystem.foundation.DemoTheme
import com.suhel.llamabro.demo.designsystem.foundation.ThemeMode
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** A chat's actions (D224): Delete asks in its own row, and only its answer deletes; Rename keeps the chat. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35], qualifiers = "w411dp-h891dp")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ChatActionsTest {
    @get:Rule val rule = createComposeRule()

    private val deleted = mutableListOf<Long>()
    private val renamed = mutableListOf<Pair<Long, String>>()
    private var open by mutableStateOf(true)

    @Composable
    private fun Sheet() {
        DemoTheme(ThemeMode.Light) {
            if (open) {
                ChatActionsSheet(
                    CHAT,
                    "Trip plan",
                    onDismiss = { open = false },
                    onRename = { id, title -> renamed += id to title },
                    onDelete = { deleted += it },
                )
            }
        }
    }

    private fun assertChoosing() {
        rule.onNodeWithText("Rename").assertIsDisplayed()
        rule.onNodeWithText("Delete").assertIsDisplayed()
        rule.onNodeWithText(QUESTION).assertDoesNotExist()
    }

    private fun assertAsking() {
        rule.onNodeWithText(QUESTION).assertIsDisplayed()
        rule.onNodeWithText("Its messages go, with any photos and recordings in them.").assertIsDisplayed()
        rule.onNodeWithText("Cancel").assertIsDisplayed()
    }

    @Test fun deleteAsksAndOnlyItsAnswerDeletes() {
        rule.setContent { Sheet() }
        rule.onNodeWithText("Delete").performClick()
        assertAsking()
        assertEquals("nothing is deleted by asking", emptyList<Long>(), deleted)

        // a tap sooner could be the second of a double tap, and is ignored
        rule.mainClock.advanceTimeBy(PAST_A_DOUBLE_TAP)
        rule.onNodeWithText("Delete").performClick()
        rule.waitForIdle()
        assertEquals(listOf(CHAT), deleted)
        assertEquals("the sheet closes", false, open)
    }

    @Test fun cancelGivesTheRowsBackAndDeletesNothing() {
        rule.setContent { Sheet() }
        rule.onNodeWithText("Delete").performClick()
        rule.onNodeWithText("Cancel").performClick()
        assertChoosing()
        assertEquals(emptyList<Long>(), deleted)
    }

    @Test fun aSheetLeftWhileItAsksDeletesNothingAndForgetsTheQuestion() {
        rule.setContent { Sheet() }
        rule.onNodeWithText("Delete").performClick()
        assertAsking()
        open = false
        rule.waitForIdle()
        open = true
        assertChoosing()
        assertEquals(emptyList<Long>(), deleted)
    }

    @Test fun aRotationKeepsTheQuestionAndDeletesNothing() {
        val screen = StateRestorationTester(rule)
        screen.setContent { Sheet() }
        rule.onNodeWithText("Delete").performClick()
        assertAsking()
        screen.emulateSavedInstanceStateRestore()
        assertAsking()
        assertEquals(emptyList<Long>(), deleted)
    }

    @Test fun renameSavesTheNameAndDeletesNothing() {
        rule.setContent { Sheet() }
        val title = rule.onNode(hasText("Trip plan") and SemanticsMatcher.keyIsDefined(SemanticsProperties.Heading))
        title.assertIsDisplayed()
        rule.onNodeWithText("Rename").performClick()
        title.assertIsDisplayed()
        rule.onNode(hasSetTextAction()).performTextReplacement("Lisbon")
        rule.onNodeWithText("Save").performClick()
        rule.waitForIdle()
        assertEquals(listOf(CHAT to "Lisbon"), renamed)
        assertEquals(emptyList<Long>(), deleted)
    }

    private companion object {
        const val CHAT = 7L
        const val PAST_A_DOUBLE_TAP = 500L
        const val QUESTION = "Delete “Trip plan”?"
    }
}
