package com.suhel.llamabro.demo.ui.chat

import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.suhel.llamabro.demo.R
import com.suhel.llamabro.demo.designsystem.foundation.DemoTheme
import com.suhel.llamabro.demo.designsystem.foundation.ThemeMode
import com.suhel.llamabro.demo.designsystem.patterns.sheets.MenuBody
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** The reply menu's Report row and its step (D265), as the sheet draws them. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35], qualifiers = "w360dp-h1600dp")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ReplyReportMenuTest {
    @get:Rule val rule = createComposeRule()

    private fun show(content: @Composable () -> Unit) = rule.setContent { DemoTheme(ThemeMode.Light) { content() } }

    @Test fun aReplyCanBeReportedFromItsMenuAndAQuestionCannot() {
        var reported = -1
        val actions = MessageActions({}, {}, {}, {}, {}, { _, _ -> }, report = { reported = it })
        show { MenuBodyOf(isReply = true, actions) }
        rule.onNodeWithText("Report this reply").performClick()
        assertEquals(1, reported)
        rule.onNodeWithText("Sends this reply, your message and the model's name to the developer").assertExists()
    }

    @Test fun aQuestionsMenuHasNoReportRow() {
        show { MenuBodyOf(isReply = false, ChatScreenActions().message) }
        rule.onNodeWithText("Report this reply").assertDoesNotExist()
        rule.onNodeWithText("Edit").assertExists()
    }

    @Test fun sendReportIsOffWhileAReportIsOnItsWay() {
        show { StepOf(ReportStep(1, sending = true)) }
        rule.onNodeWithText("Send report").assertIsNotEnabled()
    }

    @Test fun sendReportWorksWithNoNote() {
        var sent = 0
        show { StepOf(ReportStep(1), onSend = { sent++ }) }
        rule.onNodeWithText("Send report").assertIsEnabled().performClick()
        assertEquals(1, sent)
    }

    @Test fun aFailureSaysSoUnderTheFieldAndKeepsTheNote() {
        show { StepOf(ReportStep(1, note = "it was rude", failed = true)) }
        rule.onNodeWithText("Couldn't send the report. Try again.", substring = true).assertExists()
        rule.onNodeWithText("it was rude").assertExists()
        rule.onNodeWithText("Send report").assertIsEnabled()
    }

    @Test fun noFailureLineBeforeAFailure() {
        show { StepOf(ReportStep(1)) }
        rule.onNodeWithText("Couldn't send the report.", substring = true).assertDoesNotExist()
    }

    @Composable
    private fun MenuBodyOf(isReply: Boolean, actions: MessageActions) {
        Column { MessageMenuContent("The text", 1, isReply, actions, onDone = {}) }
    }

    @Composable
    private fun StepOf(step: ReportStep, onSend: () -> Unit = {}) {
        Column {
            MenuBody(
                stringResource(R.string.chat_report_reply),
                emptyList(),
                field = reportField(step, onNote = {}, onSend = onSend),
            )
        }
    }
}
