package com.suhel.llamabro.demo.ui.server

import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeUp
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.suhel.llamabro.demo.designsystem.foundation.DemoSize
import com.suhel.llamabro.demo.designsystem.foundation.DemoSpacing
import com.suhel.llamabro.demo.designsystem.foundation.DemoTheme
import com.suhel.llamabro.demo.designsystem.foundation.DemoType
import com.suhel.llamabro.demo.designsystem.foundation.ThemeMode
import com.suhel.llamabro.demo.text.asUiText
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** The docked view keeps the screen on and dim while it is shown, and goes back when serving ends. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35], qualifiers = "w411dp-h891dp")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class DockedScreenTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()

    private val showing =
        Docked.Showing(
            true,
            "16.5",
            "1 of 2".asUiText(),
            "Light".asUiText(),
            "POST /v1/messages · 200 · 12:04:51",
            "http://192.168.1.20:8080",
        )

    @Test fun dockedKeepsTheScreenOn() {
        val window = rule.activity.window
        val before = window.attributes.screenBrightness
        var shown by mutableStateOf(true)
        rule.setContent { if (shown) DemoTheme(ThemeMode.Light) { DockedHost(showing, onBack = {}) } }
        rule.waitForIdle()
        assertTrue(window.attributes.flags and WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON != 0)
        assertEquals(0.1f, window.attributes.screenBrightness, 0f)

        shown = false
        rule.waitForIdle()
        assertFalse(window.attributes.flags and WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON != 0)
        assertEquals(before, window.attributes.screenBrightness, 0f)
    }

    @Test fun landscapeUsesTheWideLayout() {
        assertEquals(DockedLayout.Wide, dockedLayoutFor(780.dp, 360.dp))
        assertEquals(DockedLayout.Tall, dockedLayoutFor(360.dp, 780.dp))
        assertEquals(DockedLayout.Tall, dockedLayoutFor(400.dp, 400.dp))
    }

    @Test
    @Config(sdk = [35], qualifiers = "w780dp-h360dp-land")
    fun sidewaysShowsTheWideArrangement() {
        rule.setContent { DemoTheme(ThemeMode.Light) { DockedContent(showing, onBack = {}) } }
        rule.onNodeWithTag("docked_wide").assertExists()
        rule.onNodeWithTag("docked_tall").assertDoesNotExist()
    }

    @Test
    @Config(sdk = [35], qualifiers = "w360dp-h780dp-port")
    fun uprightShowsTheTallArrangement() {
        rule.setContent { DemoTheme(ThemeMode.Light) { DockedContent(showing, onBack = {}) } }
        rule.onNodeWithTag("docked_tall").assertExists()
        rule.onNodeWithTag("docked_wide").assertDoesNotExist()
    }

    @Test
    @Config(sdk = [35], qualifiers = "w360dp-h780dp-port")
    fun uprightItsFiguresAreCentredAndItsFootIsAtTheBottom() {
        show(showing)
        assertCentredOverTheFoot("docked_tall")
        val speed = rule.onNodeWithTag("docked_speed").getBoundsInRoot()
        assertTrue("the speed is over the others", speed.bottom <= top("Active requests").dp)
        // the address is a figure over the status, not a line in the foot (D248)
        val address = rule.onNodeWithTag("docked_address").getBoundsInRoot()
        assertTrue("the address is under the speed", address.top >= speed.bottom)
        assertTrue("and over the status", address.bottom <= top("Active requests").dp)
    }

    @Test
    @Config(sdk = [35], qualifiers = "w780dp-h360dp-land")
    fun sidewaysItsHalvesAreCentredAndItsFootIsAtTheBottom() {
        show(showing)
        assertCentredOverTheFoot("docked_wide")
    }

    @Test
    @Config(sdk = [35], qualifiers = "w780dp-h260dp-land")
    fun theFootStaysAtTheBottomWhileTheFiguresScroll() {
        show(showing, fontScale = 2f)
        val last = rule.onNodeWithTag("docked_throttling")
        val before = rule.onNodeWithTag("docked_last").getBoundsInRoot()
        assertTrue("the foot is at the bottom", root().bottom - before.bottom <= DemoSpacing.item)
        val foot = rule.onNodeWithTag("docked_last").getBoundsInRoot().top
        assertTrue("the figures don't fit", last.getUnclippedBoundsInRoot().bottom > foot)
        rule.onNodeWithTag("docked_page").performTouchInput { swipeUp() }
        assertTrue("the last of them scrolls clear", last.getUnclippedBoundsInRoot().bottom <= foot)
        assertEquals(before, rule.onNodeWithTag("docked_last").getBoundsInRoot())
    }

    private fun root() = rule.onRoot().getBoundsInRoot()

    /** The figures' [tag]ged group is midway between the bar and the foot, which is at the window's bottom. */
    private fun assertCentredOverTheFoot(tag: String) {
        val group = rule.onNodeWithTag(tag).getBoundsInRoot()
        val foot = rule.onNodeWithTag("docked_last").getBoundsInRoot().top - DemoSpacing.block
        assertEquals(((DemoSize.topBar + foot) / 2).value, ((group.top + group.bottom) / 2).value, 1f)
        val end = rule.onNodeWithTag("docked_last").getBoundsInRoot().bottom
        assertTrue("the foot is at the bottom", root().bottom - end <= DemoSpacing.item)
    }

    @Test fun servingEndedLeavesDocked() {
        var docked: Docked by mutableStateOf(showing)
        var left = 0
        rule.setContent { DemoTheme(ThemeMode.Light) { DockedHost(docked, onBack = { left++ }) } }
        rule.waitForIdle()
        assertEquals(0, left)
        docked = Docked.Ended
        rule.waitForIdle()
        assertEquals(1, left)
    }

    @Test fun eachFigureIsUnderItsLabel() {
        show(showing)
        val figures = listOf("Tokens per second" to "16.5", "Active requests" to "1 of 2", "Throttling" to "Light")
        for ((label, value) in figures) {
            assertTrue(label, top(value) > top(label))
        }
        rule.onNodeWithText("tokens per second").assertDoesNotExist()
        // the speed leads, alone at the largest size
        assertEquals(DemoType.glanceLarge.fontSize, layoutOf("16.5").layoutInput.style.fontSize)
        assertEquals(DemoType.screenTitle.fontSize, layoutOf("1 of 2").layoutInput.style.fontSize)
        assertEquals(DemoType.screenTitle.fontSize, layoutOf("Light").layoutInput.style.fontSize)
    }

    @Test fun beforeAnyRequestItSaysSoOnce() {
        show(showing.copy(asked = false, speed = null, last = null))
        rule.onAllNodesWithText("No requests yet", useUnmergedTree = true).assertCountEquals(1)
        rule.onNode(hasTestTag("docked_speed") and hasText("Status")).assertExists()
        rule.onAllNodesWithText("Tokens per second").assertCountEquals(0)
        rule.onAllNodesWithText("—", useUnmergedTree = true).assertCountEquals(0)
    }

    @Test fun aRequestThatWroteNothingIsNotNoRequests() {
        show(showing.copy(speed = null, last = "/v1/models · 401 · 12:04:51"))
        rule.onAllNodesWithText("No requests yet", useUnmergedTree = true).assertCountEquals(0)
        rule.onNode(hasText("Tokens per second") and hasText("No speed yet")).assertExists()
        rule.onNodeWithText("/v1/models · 401 · 12:04:51").assertExists()
    }

    @Test
    @Config(sdk = [35], qualifiers = "w360dp-h780dp-port")
    fun uprightAtTwiceTheFontNothingIsCut() = assertNothingIsCut()

    @Test
    @Config(sdk = [35], qualifiers = "w780dp-h360dp-land")
    fun sidewaysAtTwiceTheFontNothingIsCut() = assertNothingIsCut()

    private fun assertNothingIsCut() {
        val fast = showing.copy(speed = "1024.5", busy = "4 of 4".asUiText(), heat = "Emergency".asUiText())
        show(fast, fontScale = 2f)
        val foot = listOf(fast.last!!, fast.url!!)
        val figures = listOf("Tokens per second", "1024.5", "Active requests", "4 of 4", "Throttling", "Emergency")
        for (text in foot + figures) assertFalse("\"$text\" is cut", layoutOf(text).isCut())
        for (text in foot) rule.onNodeWithText(text).assertIsDisplayed()
        for (text in figures) rule.onNodeWithText(text, useUnmergedTree = true).performScrollTo().assertIsDisplayed()
        assertEquals(1, layoutOf("1024.5").lineCount)
    }

    private fun show(docked: Docked.Showing, fontScale: Float = 1f) =
        rule.setContent {
            val density = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(density.density, fontScale)) {
                DemoTheme(ThemeMode.Light) { DockedContent(docked, onBack = {}) }
            }
        }

    private fun node(text: String) = rule.onNodeWithText(text, useUnmergedTree = true).fetchSemanticsNode()

    private fun top(text: String) = node(text).boundsInRoot.top

    private fun layoutOf(text: String): TextLayoutResult {
        val results = mutableListOf<TextLayoutResult>()
        node(text)
            .config[SemanticsActions.GetTextLayoutResult]
            .action
            ?.invoke(results)
        return results.single()
    }

    /** Whether any of the text is missing: cut short with an ellipsis, or drawn outside its box. */
    private fun TextLayoutResult.isCut(): Boolean =
        (0 until lineCount).any { line ->
            isLineEllipsized(line) ||
                getLineRight(line) - getLineLeft(line) > size.width + 1 ||
                getLineBottom(line) > size.height + 1
        }
}
