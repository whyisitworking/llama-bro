package com.suhel.llamabro.demo.ui.models

import androidx.activity.ComponentDialog
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.click
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.suhel.llamabro.demo.designsystem.foundation.DemoSize
import com.suhel.llamabro.demo.designsystem.foundation.DemoSpacing
import com.suhel.llamabro.demo.designsystem.foundation.DemoTheme
import com.suhel.llamabro.demo.designsystem.foundation.ThemeMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowDialog

/** The card's foot for a model on the phone: one filled button, its text actions, and Remove asked in its place. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35], qualifiers = "w360dp-h640dp")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ModelCardFootTest {
    @get:Rule
    val rule = createComposeRule()

    private val model = ModelsPreviewData.deepOnPhone
    private val onPhone = CardPreviews.states.single { it.first == "On this phone" }.second
    private var removing by mutableStateOf<RemoveQuestion?>(null)
    private val did = mutableListOf<String>()

    private val actions =
        CardActions(
            onAnotherSize = { did += "another" },
            onUseForNewChats = { did += "default" },
            onRemove = { removing = RemoveQuestion.Remove(model) },
            onConfirmRemove = { did += "removed" },
            onKeepModel = {
                removing = null
                did += "kept"
            },
            onStartChat = { did += "chat" },
        )

    private fun show(foot: CardFoot = onPhone.foot, chatWith: Boolean = true) {
        rule.setContent {
            DemoTheme(ThemeMode.Light) {
                ModelCardSheet(
                    onPhone.copy(foot = foot),
                    actions,
                    onDismiss = { did += "closed" },
                    chatWith = chatWith,
                    removing = removing,
                )
            }
        }
        rule.waitForIdle()
    }

    @Test
    fun theTextActionsShareOneLineUnderTheFullWidthButton() {
        show()
        val chat = rule.onNodeWithTag("chat_with").getBoundsInRoot()
        assertEquals(DemoSpacing.gutter.value, chat.left.value, 1f)
        val tags = listOf("another_size", "use_for_new_chats", "remove_model")
        val links = tags.map { rule.onNodeWithTag(it).getBoundsInRoot() }
        for (link in links) {
            assertEquals("under the button, on one line", chat.bottom.value, link.top.value, 1f)
            assertEquals(DemoSize.target.value, (link.bottom - link.top).value, 1f)
        }
        assertTrue("none over another", links.zipWithNext().all { (a, b) -> a.right <= b.left })
        tags.take(2).forEach { rule.onNodeWithTag(it).performClick() }
        rule.onNodeWithTag("chat_with").performClick()
        assertEquals(listOf("another", "default", "chat"), did)
    }

    @Test
    fun removeAsksInPlaceOnTheGutterAndBackKeepsTheModel() {
        show()
        val top = rule.onNodeWithContentDescription("Drag handle").getBoundsInRoot().top
        rule.onNodeWithTag("remove_model").performClick()
        rule.waitForIdle()
        val question = rule.onNodeWithText("Remove Qwen3.5\u00A04B?")
        question.assertIsDisplayed()
        assertEquals("on the gutter", DemoSpacing.gutter.value, question.getBoundsInRoot().left.value, 1f)
        val remove = rule.onNodeWithText("Remove").getBoundsInRoot()
        assertEquals("ends on the gutter", (SCREEN - DemoSpacing.gutter.value), remove.right.value, 1f)
        rule.onNodeWithTag("chat_with").assertDoesNotExist()
        assertEquals("the sheet stays", top, rule.onNodeWithContentDescription("Drag handle").getBoundsInRoot().top)

        rule.runOnUiThread {
            (ShadowDialog.getLatestDialog() as ComponentDialog).onBackPressedDispatcher.onBackPressed()
        }
        rule.waitForIdle()
        assertEquals("Back answers the question before it closes the card", listOf("kept"), did)
        rule.onNodeWithTag("remove_model").performClick()
        rule.mainClock.advanceTimeBy(PAST_A_DOUBLE_TAP)
        rule.onNodeWithText("Remove").performClick()
        assertEquals(listOf("kept", "removed"), did)
    }

    @Test
    fun aDoubleTapOnRemoveOnlyAsks() {
        show()
        val place =
            rule
                .onNodeWithTag("remove_model")
                .fetchSemanticsNode()
                .boundsInRoot
                .center
        // the card is in a window of its own, the last root
        val card = rule.onAllNodes(isRoot()).onLast()
        // the clock stops as soon as the question's confirm, which rises as the foot grows, is under the finger
        rule.mainClock.autoAdvance = false
        card.performTouchInput { click(place) }
        rule.mainClock.advanceTimeUntil {
            rule.onAllNodes(hasText("Remove Qwen3.5\u00A04B?")).fetchSemanticsNodes().isNotEmpty() &&
                rule
                    .onNodeWithText("Remove")
                    .fetchSemanticsNode()
                    .boundsInRoot
                    .contains(place)
        }
        card.performTouchInput { click(place) }
        rule.mainClock.autoAdvance = true
        rule.waitForIdle()
        rule.onNodeWithText("Remove Qwen3.5\u00A04B?").assertIsDisplayed()
        assertEquals(emptyList<String>(), did)
    }

    @Test
    fun theDefaultModelAndACardFromItsChatOfferOnlyWhatApplies() {
        show(CardFoot.OnPhone(model.copy(isDefault = true), chats = true, another = false), chatWith = false)
        for (tag in listOf("chat_with", "another_size", "use_for_new_chats")) {
            rule.onNodeWithTag(tag).assertDoesNotExist()
        }
        rule.onNodeWithTag("remove_model").assertIsDisplayed()
    }

    private companion object {
        const val SCREEN = 360f

        /** Longer than a double tap can take: the question ignores a touch before that. */
        const val PAST_A_DOUBLE_TAP = 500L
    }
}
