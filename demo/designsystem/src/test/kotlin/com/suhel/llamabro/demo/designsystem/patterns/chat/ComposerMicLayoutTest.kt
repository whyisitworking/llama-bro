package com.suhel.llamabro.demo.designsystem.patterns.chat

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.suhel.llamabro.demo.designsystem.foundation.DemoSize
import com.suhel.llamabro.demo.designsystem.foundation.DemoTheme
import com.suhel.llamabro.demo.designsystem.foundation.ThemeMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** What the message bar shows while its mic is used (D192), where, and for how long. */
@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "w360dp-h780dp-xhdpi")
class ComposerMicLayoutTest : ComposerMicFixture() {
    /** Lifting on the lock as it is drawn: [onLock] says where on it, from wherever on the mic's slot the hold began. */
    private fun liftOnTheLock(onLock: (Rect) -> Offset) {
        show()
        val slot = mic.fetchSemanticsNode().boundsInRoot.center
        val edge = with(rule.density) { 22.dp.toPx() }
        for (start in listOf(slot, slot - Offset(0f, edge), slot + Offset(-edge, edge))) {
            calls.clear()
            rule.onRoot().performTouchInput { down(start) }
            rule.mainClock.advanceTimeBy(LONG_PRESS)
            rule.waitForIdle()
            val lock = rule.onNodeWithContentDescription(LOCK).fetchSemanticsNode().boundsInRoot
            rule.onRoot().performTouchInput { moveTo(onLock(lock)) }
            rule.onRoot().performTouchInput { up() }
            rule.waitForIdle()
            assertEquals("from $start to ${onLock(lock)}", listOf("record"), calls)
            shows("Recording, hands-free")
            rule.runOnIdle { state = state.copy(recording = null) }
            rule.waitForIdle()
        }
    }

    @Test fun theLocksNearEdgeIsWhereTheSlideLocksInEveryLayout() {
        var shown by mutableStateOf(state)
        var fontScale by mutableFloatStateOf(1f)
        var direction by mutableStateOf(LayoutDirection.Ltr)
        rule.setContent {
            val density = LocalDensity.current.density
            CompositionLocalProvider(
                LocalDensity provides Density(density, fontScale),
                LocalLayoutDirection provides direction,
            ) {
                DemoTheme(ThemeMode.Light) {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.BottomCenter) {
                        Composer(shown.copy(recording = state.recording), "Message", {}, {}, {}, {}, {}, voice = voice)
                    }
                }
            }
        }
        val layouts =
            listOf(state, state.copy(think = ThinkLevel.Off, canTalk = true), state.copy(hasAttachment = true))
        for (layout in layouts) {
            for (scale in listOf(1f, 2f)) {
                for (way in LayoutDirection.entries) {
                    rule.runOnIdle {
                        state = state.copy(recording = null)
                        shown = layout
                        fontScale = scale
                        direction = way
                    }
                    calls.clear()
                    lockFromTheMic("$layout x$scale $way")
                }
            }
        }
    }

    /** The lock is drawn where the slide up locks, [DemoSize.slideToLock] over the mic, and not a moment before. */
    private fun lockFromTheMic(layout: String) {
        rule.waitForIdle()
        val centre = mic.fetchSemanticsNode().boundsInRoot.center
        hold()
        val lock = rule.onNodeWithContentDescription(LOCK).fetchSemanticsNode().boundsInRoot
        assertEquals(layout, with(rule.density) { DemoSize.slideToLock.toPx() }, centre.y - lock.bottom, 1f)
        assertEquals(layout, centre.x, lock.center.x, 1f)
        assertTrue("$layout: it is on the screen", lock.top >= 0f)
        rule.onRoot().performTouchInput { moveTo(Offset(centre.x, lock.bottom + 2f)) }
        rule.waitForIdle()
        shows("Recording")
        rule.onRoot().performTouchInput { moveTo(Offset(centre.x, lock.bottom - 2f)) }
        rule.waitForIdle()
        shows("Recording, hands-free")
        lift()
        assertEquals(layout, listOf("record"), calls)
    }

    @Test fun justShortOfTheLockALiftSends() {
        show()
        val slot = mic.fetchSemanticsNode().boundsInRoot.center
        hold()
        val lock = rule.onNodeWithContentDescription(LOCK).fetchSemanticsNode().boundsInRoot
        rule.onRoot().performTouchInput { moveTo(Offset(slot.x, lock.bottom + 2f)) }
        lift()
        assertEquals(listOf("record", "release"), calls)
    }

    @Test fun theWordsStayAheadOfTheFingerUntilItCancels() {
        // the largest words beside the empty slot, where they have the least room
        state = state.copy(think = ThinkLevel.Off, canTalk = true)
        show(fontScale = 2f)
        val slot = mic.fetchSemanticsNode().boundsInRoot.center
        hold()
        val words = rule.onNodeWithText("Slide to cancel", useUnmergedTree = true)
        repeat(7) { step ->
            slide(x = -17f)
            val finger = slot.x - with(rule.density) { ((step + 1) * 17).dp.toPx() }
            val node = words.fetchSemanticsNode()
            assertTrue("after step $step", node.positionInRoot.x + node.size.width < finger)
        }
        assertEquals("at 119 dp", listOf("record"), calls)
        slide(x = -1f)
        assertEquals("at 120 dp", listOf("record", "discard"), calls)
        lift()
    }

    @Test fun theFieldKeepsItsFocusUnderAHoldSoTheKeyboardAndTheBarStay() {
        show()
        rule.onNode(hasSetTextAction()).performClick()
        rule.onNode(hasSetTextAction()).assertIsFocused()
        hold()
        // it is unseen, and there is nothing to type in meanwhile
        rule.onAllNodes(hasSetTextAction()).assertCountEquals(0)
        slide(x = -130f)
        rule.onNode(hasSetTextAction()).assertIsFocused()
        lift()
    }

    @Test fun aRecordingThrownAwayIsOnlySaidToBeDiscardedAsItLeaves() {
        show(animations = 1f)
        hold()
        rule.mainClock.autoAdvance = false
        rule.onRoot().performTouchInput { moveBy(Offset(-130.dp.toPx(), 0f)) }
        // the frame that recomposes
        rule.mainClock.advanceTimeByFrame()
        repeat(FRAMES) { frame ->
            rule.mainClock.advanceTimeByFrame()
            rule.onAllNodesWithContentDescription("Recording, hands-free").assertCountEquals(0)
            assertEquals(
                "frame $frame",
                0,
                rule.onAllNodesWithContentDescription("Recording").fetchSemanticsNodes().size,
            )
        }
        rule.mainClock.autoAdvance = true
        shows("Recording discarded")
        lift()
    }

    @Test fun theRecordingAndTheTextAreNeverShownTogether() {
        show(animations = 1f)
        val at = mic.fetchSemanticsNode().boundsInRoot.center
        rule.mainClock.autoAdvance = false
        rule.onRoot().performTouchInput { down(at) }
        repeat(2 * FRAMES) { frame ->
            rule.mainClock.advanceTimeByFrame()
            val recording = rule.onAllNodesWithContentDescription("Recording").fetchSemanticsNodes().size
            val text = rule.onAllNodes(hasSetTextAction()).fetchSemanticsNodes().size
            assertEquals("frame $frame", 1, recording + text)
        }
        rule.mainClock.autoAdvance = true
        shows("Recording")
        lift()
    }

    @Test fun whatIsReleasedKeepsItsLayoutUntilItHasGone() {
        state = state.copy(think = ThinkLevel.Off, canTalk = true)
        show(
            voice.copy(onRecordRelease = {
                calls += "release"
                state = state.copy(recording = live.copy(live = false, settling = true))
            }),
        )
        hold()
        val line = rule.onNodeWithContentDescription("Recording").getUnclippedBoundsInRoot()
        lift()
        assertEquals(line, rule.onNodeWithContentDescription("Recording stopped").getUnclippedBoundsInRoot())
        rule.onAllNodesWithText("Slide to cancel").assertCountEquals(0)
        hasNo("Think")
        rule.onNodeWithContentDescription("Send the voice message").assertIsNotEnabled()
        rule.runOnIdle { state = state.copy(recording = null) }
        shows("Think")
        shows("Dictate")
    }

    @Test fun dictationSaysItIsWritingDownBesideTheWords() {
        state = state.copy(dictation = listening)
        show()
        shows("Listening, 0:02")
        rule.runOnIdle { state = state.copy(dictation = listening.copy(listening = false)) }
        shows("Writing it down, 0:02").assert(SemanticsMatcher.keyIsDefined(SemanticsProperties.LiveRegion))
    }

    @Test fun doneWaitsForDictationToListen() {
        state = state.copy(dictation = DictationBar("", emptyList(), "0:00", listening = true, preparing = true))
        show()
        rule.onNodeWithContentDescription("Done").assertIsNotEnabled()
    }

    @Test fun liftingOnTheLocksNearEdgeLocks() = liftOnTheLock { it.bottomCenter }

    @Test fun liftingOnTheLocksCentreLocks() = liftOnTheLock { it.center }

    @Test fun liftingOnTheLocksFarEdgeLocks() = liftOnTheLock { it.topCenter }

    @Test fun aHeldRecordingThatReachedItsEndOffersNoLock() {
        show()
        hold()
        rule.runOnIdle { state = state.copy(recording = live.copy(live = false)) }
        shows("Recording stopped")
        hasNo(LOCK)
        lift()
        assertEquals(listOf("record", "release"), calls)
    }

    @Test fun aRecordingBeingSentOffersNeitherDiscardNorSend() {
        state = state.copy(recording = live.copy(live = false, settling = true))
        show()
        hasNo("Discard the recording")
        rule.onNodeWithContentDescription("Send the voice message").assertIsNotEnabled()
    }

    @Test fun nothingInTheRowMovesWhileTheMicIsUsed() {
        val layouts =
            listOf(
                state.copy(),
                state.copy(think = ThinkLevel.Off, canTalk = true),
                state.copy(think = ThinkLevel.Off, hasAttachment = true),
            )
        show()
        for (idle in layouts) {
            rule.runOnIdle { state = idle }
            val rest = bounds("Dictate")
            val think = idle.think?.let { bounds("Think") }
            rule.runOnIdle { state = idle.copy(dictation = listening) }
            assertEquals("$idle", rest, bounds("Done"))
            assertEquals("$idle", think, idle.think?.let { bounds("Think") })
            rule.runOnIdle { state = idle.copy(recording = live) }
            assertEquals("$idle", rest, bounds("Send the voice message"))
            assertEquals("$idle", think, idle.think?.let { bounds("Think") })
            rule.runOnIdle { state = idle.copy(dictation = null) }
            rule.mainClock.advanceTimeBy(1_000)
        }
    }

    @Test fun atTheLargestFontTheWordsFitBesideTheHeldMicInBothDirections() {
        state = state.copy(think = ThinkLevel.Off, canTalk = true)
        show(fontScale = 2f, direction = LayoutDirection.Rtl)
        hold()
        val results = mutableListOf<TextLayoutResult>()
        val words = rule.onNodeWithText("Slide to cancel", useUnmergedTree = true)
        words.performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(results) }
        val laidOut = results.single()
        assertEquals(1, laidOut.lineCount)
        assertFalse("the words are cut", laidOut.isLineEllipsized(0))
        assertTrue("the words are cut", laidOut.size.width >= laidOut.multiParagraph.maxIntrinsicWidth)
        lift()
    }

    /** The empty bar was a row taller with the mic than with Send while a line taught the hold (D243). */
    @Test fun theMicAddsNoRowToTheEmptyBar() {
        show()
        val withMic = rule.onNodeWithTag(BAR).getUnclippedBoundsInRoot().run { bottom - top }
        rule.runOnIdle { state = state.copy(canRecord = false) }
        rule.waitForIdle()
        assertEquals(withMic, rule.onNodeWithTag(BAR).getUnclippedBoundsInRoot().run { bottom - top })
    }

    /** Where it starts and ends along the row: the words make the bar taller, which on the page grows upward. */
    private fun bounds(description: String): Pair<Dp, Dp> {
        rule.waitForIdle()
        return rule.onNode(hasContentDescription(description)).getUnclippedBoundsInRoot().run { left to right }
    }
}
