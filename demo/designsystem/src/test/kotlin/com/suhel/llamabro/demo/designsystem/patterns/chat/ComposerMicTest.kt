package com.suhel.llamabro.demo.designsystem.patterns.chat

import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.requestFocus
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.suhel.llamabro.demo.designsystem.foundation.DemoTheme
import com.suhel.llamabro.demo.designsystem.foundation.ThemeMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** The message bar's mic (D192) under a finger, a screen reader and a keyboard: what each makes it do. */
@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "w360dp-h780dp-xhdpi")
class ComposerMicTest : ComposerMicFixture() {
    @Test fun aTapDictatesWithoutABuzz() {
        show()
        mic.performClick()
        assertEquals(listOf("dictate"), calls)
        assertEquals(emptyList<HapticFeedbackType>(), buzzes)
    }

    @Test fun aHoldRecordsAtTheTimeoutWithOneBuzzAndTheBarSaysHowToCancelAndLock() {
        show()
        rule.onRoot().performTouchInput { down(Offset(0f, 0f)) }
        lift()
        val at = mic.fetchSemanticsNode().boundsInRoot.center
        rule.mainClock.autoAdvance = false
        rule.onRoot().performTouchInput { down(at) }
        rule.mainClock.advanceTimeBy(300)
        assertEquals("a hold isn't one before the timeout", emptyList<String>(), calls)
        rule.mainClock.autoAdvance = true
        rule.mainClock.advanceTimeBy(300)
        rule.waitForIdle()
        assertEquals(listOf("record"), calls)
        assertEquals(listOf(HapticFeedbackType.LongPress), buzzes)
        shows("Recording")
        shows(LOCK)
        rule.onNodeWithText("Slide to cancel").assertIsDisplayed()
        // what only works with no finger on the mic isn't offered
        hasNo("Discard the recording")
        hasNo("Send the voice message")
        hasNo("Dictate")
    }

    @Test fun theFingerKeepsItsHoldWhenTheBarTurnsIntoTheRecording() {
        show()
        hold()
        slide(x = -20f)
        lift()
        assertEquals(listOf("record", "release"), calls)
        shows("Dictate")
    }

    @Test fun slidingToTheStartDiscardsSaysSoAndTheLiftSendsNothing() {
        show()
        hold()
        slide(x = -130f)
        assertEquals(listOf("record", "discard"), calls)
        assertEquals("the hold's and the cancel's", 2, buzzes.size)
        shows("Recording discarded")
            .assert(SemanticsMatcher.keyIsDefined(SemanticsProperties.LiveRegion))
        lift()
        assertEquals(listOf("record", "discard"), calls)
        rule.mainClock.advanceTimeBy(3_000)
        rule.waitForIdle()
        hasNo("Recording discarded")
        shows("Dictate")
    }

    @Test fun inARightToLeftLayoutTheSlideToCancelGoesRight() {
        show(direction = LayoutDirection.Rtl)
        hold()
        slide(x = -60f)
        slide(x = 60f)
        assertEquals(listOf("record"), calls)
        slide(x = 130f)
        assertEquals(listOf("record", "discard"), calls)
    }

    @Test fun slidingUpLocksTheRecordingForDiscardAndSend() {
        show()
        hold()
        slide(y = -90f)
        assertEquals(listOf("record"), calls)
        assertEquals(2, buzzes.size)
        shows("Recording, hands-free")
        hasNo(LOCK)
        // the same finger has nothing left to do, and the lift on ↑ doesn't send
        slide(x = -200f)
        lift()
        assertEquals(listOf("record"), calls)
        rule.onNodeWithContentDescription("Send the voice message").performClick()
        assertEquals(listOf("record", "send"), calls)
        rule.onNodeWithContentDescription("Discard the recording").performClick()
        assertEquals(listOf("record", "send", "discard"), calls)
        shows("Recording discarded")
    }

    @Test fun aDiscardTheAppRefusesIsNotSaidToHaveHappened() {
        mayDiscard = false
        state = state.copy(recording = live)
        show()
        rule.onNodeWithContentDescription("Discard the recording").performClick()
        assertEquals(listOf("discard"), calls)
        // it was being sent, and has been
        rule.runOnIdle { state = state.copy(recording = null) }
        rule.waitForIdle()
        hasNo("Recording discarded")
    }

    @Test fun aSecondFingerCanDiscardAHeldRecording() {
        show()
        hold()
        val cancel = rule.onNodeWithText("Slide to cancel").fetchSemanticsNode().boundsInRoot
        assertTrue("a 48 dp target", cancel.height >= with(rule.density) { 48.dp.toPx() })
        rule.onRoot().performTouchInput {
            down(1, cancel.center)
            up(1)
        }
        rule.waitForIdle()
        assertEquals(listOf("record", "discard"), calls)
        lift()
        assertEquals(listOf("record", "discard"), calls)
    }

    @Test fun aTouchTheSystemTakesKeepsTheRecordingForDiscardOrSend() {
        show()
        hold()
        rule.onRoot().performTouchInput { cancel() }
        rule.waitForIdle()
        assertEquals(listOf("record", "interrupted"), calls)
        shows("Recording stopped")
        shows("Discard the recording")
        shows("Send the voice message")
    }

    @Test fun aBarThatLeavesTheScreenUnderTheFingerInterruptsTheRecording() {
        var shown by mutableStateOf(true)
        rule.setContent {
            DemoTheme(ThemeMode.Light) {
                Box(Modifier.fillMaxWidth().height(200.dp)) {
                    if (shown) Composer(state, "Message", {}, {}, {}, {}, {}, voice = voice)
                }
            }
        }
        hold()
        rule.runOnIdle { shown = false }
        rule.waitForIdle()
        assertEquals(listOf("record", "interrupted"), calls)
    }

    @Test fun aFontSizeChangedUnderTheFingerInterruptsTheRecording() {
        var fontScale by mutableFloatStateOf(1f)
        rule.setContent {
            val density = LocalDensity.current.density
            CompositionLocalProvider(LocalDensity provides Density(density, fontScale)) {
                DemoTheme(ThemeMode.Light) {
                    Composer(state, "Message", {}, {}, {}, {}, {}, voice = voice)
                }
            }
        }
        hold()
        rule.runOnIdle { fontScale = 1.5f }
        rule.waitForIdle()
        assertEquals(listOf("record", "interrupted"), calls)
        shows("Send the voice message")
        lift()
        assertEquals(listOf("record", "interrupted"), calls)
    }

    @Test fun aHoldThatCanOnlyAskForTheMicrophoneNeitherBuzzesNorSends() {
        mayRecord = false
        show()
        hold()
        assertEquals(listOf("record"), calls)
        assertEquals(emptyList<HapticFeedbackType>(), buzzes)
        shows("Dictate")
        slide(x = -200f)
        lift()
        assertEquals(listOf("record"), calls)
        hasNo("Recording discarded")
    }

    @Test fun aRecordingThatFailsUnderTheFingerLeavesNothingToSlide() {
        show()
        hold()
        rule.runOnIdle { state = state.copy(recording = null) }
        shows("Dictate")
        slide(x = -200f)
        assertEquals("the hold's buzz only: nothing was thrown away", 1, buzzes.size)
        hasNo("Recording discarded")
        lift()
    }

    @Test fun theBarMovingUnderAStillFingerIsNoSlide() {
        var above by mutableIntStateOf(0)
        rule.setContent {
            DemoTheme(ThemeMode.Light) {
                Column {
                    Spacer(Modifier.height(above.dp))
                    Composer(state, "Message", {}, {}, {}, {}, {}, voice = voice)
                }
            }
        }
        hold()
        // the keyboard closes: the bar goes down, and the finger is now far above the mic
        rule.runOnIdle { above = 300 }
        slide(x = -1f)
        shows("Recording")
        lift()
        assertEquals(listOf("record", "release"), calls)
    }

    @Test fun aDragFromTheMicBeforeTheTimeoutIsTheParents() {
        val dragged = draggedParent()
        val at = mic.fetchSemanticsNode().boundsInRoot.center
        rule.onRoot().performTouchInput {
            down(at)
            repeat(10) { moveBy(Offset(-10.dp.toPx(), 0f)) }
            up()
        }
        rule.waitForIdle()
        assertTrue("the parent got ${dragged()} px", dragged() < 0f)
        assertEquals(emptyList<String>(), calls)
    }

    @Test fun aSlideOfAHeldMicNeverReachesTheParentEvenOnceDiscarded() {
        val dragged = draggedParent()
        hold()
        repeat(20) { slide(x = -10f) }
        assertEquals(listOf("record", "discard"), calls)
        assertEquals(0f, dragged(), 0f)
        lift()
    }

    /** The bar in a parent that drags sideways, as the drawer's page does; returns how far it was dragged. */
    private fun draggedParent(): () -> Float {
        var dragged = 0f
        show(modifier = {
            Modifier.draggable(rememberDraggableState { dragged += it }, Orientation.Horizontal)
        })
        return { dragged }
    }

    @Test fun theMicIsNamedForItsTapWithRecordingAsItsLongClickAndAnAction() {
        show()
        val config = mic.fetchSemanticsNode().config
        assertEquals("Record a voice message", config[SemanticsActions.OnLongClick].label)
        assertEquals(listOf("Record a voice message"), config[SemanticsActions.CustomActions].map { it.label })
        mic.performSemanticsAction(SemanticsActions.OnClick)
        assertEquals(listOf("dictate"), calls)
    }

    @Test fun recordingByActionHasNoFingerSoItGoesOnUntilDiscardOrSend() {
        show()
        rule.runOnIdle {}
        mic.performSemanticsAction(SemanticsActions.OnLongClick)
        rule.waitForIdle()
        shows("Recording, hands-free")
        shows("Discard the recording")
        shows("Send the voice message")
    }

    @Test fun theNamedActionRecordsToo() {
        show()
        val action =
            mic
                .fetchSemanticsNode()
                .config[SemanticsActions.CustomActions]
                .single()
        rule.runOnUiThread { action.action() }
        rule.waitForIdle()
        assertEquals(listOf("action"), calls)
        shows("Recording, hands-free")
    }

    @OptIn(ExperimentalTestApi::class)
    @Test
    fun enterDictates() {
        show()
        // a button takes focus only when the phone is used with keys
        rule.runOnIdle { inputMode.requestInputMode(InputMode.Keyboard) }
        mic.requestFocus()
        mic.performKeyInput { keyDown(Key.Enter) }
        mic.performKeyInput { keyUp(Key.Enter) }
        rule.waitForIdle()
        assertEquals(listOf("dictate"), calls)
    }

    @Test fun withoutDictationATapOnlyAsksForTheLineAndAnActivationRecords() {
        show(voice.copy(onDictate = null))
        val record = rule.onNodeWithContentDescription("Record a voice message")
        assertNull(record.fetchSemanticsNode().config.getOrNull(SemanticsActions.OnLongClick))
        record.performClick()
        assertEquals(listOf("hint"), calls)
        record.performSemanticsAction(SemanticsActions.OnClick)
        assertEquals(listOf("hint", "action"), calls)
    }

    @Test fun theSecondTapOfADoubleTapOnDoneStartsNoDictation() {
        state = state.copy(dictation = listening)
        show()
        rule.waitForIdle()
        rule.mainClock.autoAdvance = false
        rule.runOnIdle { state = state.copy(dictation = null) }
        rule.waitForIdle()
        // long enough for the mic to be back, and well within a double tap
        rule.mainClock.advanceTimeBy(100)
        mic.performClick()
        assertEquals(emptyList<String>(), calls)
        rule.mainClock.autoAdvance = true
        rule.mainClock.advanceTimeBy(500)
        rule.waitForIdle()
        mic.performClick()
        assertEquals(listOf("dictate"), calls)
    }
}
