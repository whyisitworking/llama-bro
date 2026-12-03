package com.suhel.llamabro.demo.designsystem.patterns.chat

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.hapticfeedback.HapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.InputModeManager
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.suhel.llamabro.demo.designsystem.foundation.DemoTheme
import com.suhel.llamabro.demo.designsystem.foundation.LocalAnimatorDurationScale
import com.suhel.llamabro.demo.designsystem.foundation.ThemeMode
import org.junit.Rule

/**
 * The message bar over a stand-in for the app: it records when asked, if it may, and lets the recording go when it is
 * sent or thrown away. It notes what the bar asked for ([calls]) and what it buzzed ([buzzes]).
 */
abstract class ComposerMicFixture {
    @get:Rule
    val rule = createComposeRule()

    protected val calls = mutableListOf<String>()
    protected val buzzes = mutableListOf<HapticFeedbackType>()
    protected var mayRecord = true
    protected var mayDiscard = true
    protected lateinit var inputMode: InputModeManager
    protected var state by mutableStateOf(
        ComposerState("", canAttach = true, think = null, busy = false, canRecord = true),
    )
    protected val live = RecordingState(listOf(0.2f, 0.8f), "0:01", live = true)
    protected val listening = DictationBar("Call the bank", listOf(0.5f), "0:02", listening = true)

    protected val voice =
        ComposerVoiceActions(
            onDictate = { calls += "dictate" },
            onFinishDictation = { calls += "finish" },
            onDiscardDictation = { calls += "discard dictation" },
            onHold = {
                calls += "record"
                if (mayRecord) state = state.copy(recording = live)
                mayRecord
            },
            onRecord = {
                calls += "action"
                state = state.copy(recording = live)
            },
            onRecordRelease = {
                calls += "release"
                state = state.copy(recording = null)
            },
            onRecordInterrupted = {
                calls += "interrupted"
                state = state.copy(recording = live.copy(live = false))
            },
            onDiscard = {
                calls += "discard"
                if (mayDiscard) state = state.copy(recording = null)
                mayDiscard
            },
            onSend = { calls += "send" },
            onTalk = { calls += "talk" },
        )

    protected fun show(
        actions: ComposerVoiceActions = voice,
        direction: LayoutDirection = LayoutDirection.Ltr,
        fontScale: Float = 1f,
        animations: Float = 0f,
        modifier: @Composable () -> Modifier = { Modifier },
    ) {
        rule.setContent {
            inputMode = LocalInputModeManager.current
            val density = LocalDensity.current
            CompositionLocalProvider(
                LocalHapticFeedback provides
                    object : HapticFeedback {
                        override fun performHapticFeedback(hapticFeedbackType: HapticFeedbackType) {
                            buzzes += hapticFeedbackType
                        }
                    },
                LocalLayoutDirection provides direction,
                LocalDensity provides Density(density.density, fontScale),
                LocalAnimatorDurationScale provides animations,
            ) {
                DemoTheme(ThemeMode.Light) {
                    // as a message bar is, at the bottom of its page
                    Box(modifier().fillMaxSize(), contentAlignment = Alignment.BottomCenter) {
                        Composer(state, "Message", {}, {}, {}, {}, {}, Modifier.testTag(BAR), voice = actions)
                    }
                }
            }
        }
    }

    protected val mic get() = rule.onNodeWithContentDescription("Dictate")

    /** A finger on the mic, held past the long-press timeout. It stays down, so later touches go on the root. */
    protected fun hold() {
        val at = mic.fetchSemanticsNode().boundsInRoot.center
        rule.onRoot().performTouchInput { down(at) }
        rule.mainClock.advanceTimeBy(LONG_PRESS)
        rule.waitForIdle()
    }

    protected fun slide(x: Float = 0f, y: Float = 0f) {
        rule.onRoot().performTouchInput { moveBy(Offset(x.dp.toPx(), y.dp.toPx())) }
        rule.waitForIdle()
    }

    protected fun lift() {
        rule.onRoot().performTouchInput { up() }
        rule.waitForIdle()
    }

    protected fun shows(description: String) = rule.onNodeWithContentDescription(description).assertIsDisplayed()

    protected fun hasNo(description: String) = rule.onAllNodesWithContentDescription(description).assertCountEquals(0)

    protected companion object {
        /** Past the 250 ms a discarded recording takes to slide out. */
        const val FRAMES = 20
        const val BAR = "bar"
        const val LOCK = "Slide up to record hands-free"

        /** Past the long-press timeout (Robolectric's default is 400 ms). */
        const val LONG_PRESS = 600L
    }
}
