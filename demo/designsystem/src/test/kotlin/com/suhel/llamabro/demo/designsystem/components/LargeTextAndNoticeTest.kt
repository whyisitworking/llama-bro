package com.suhel.llamabro.demo.designsystem.components

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.height
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.suhel.llamabro.demo.designsystem.foundation.DemoSize
import com.suhel.llamabro.demo.designsystem.foundation.DemoTheme
import com.suhel.llamabro.demo.designsystem.foundation.DemoType
import com.suhel.llamabro.demo.designsystem.foundation.LightDemoColors
import com.suhel.llamabro.demo.designsystem.foundation.ThemeMode
import com.suhel.llamabro.demo.designsystem.layout.isLargeText
import com.suhel.llamabro.demo.designsystem.patterns.chat.LimitLine
import com.suhel.llamabro.demo.designsystem.patterns.chat.ModelBubble
import com.suhel.llamabro.demo.designsystem.patterns.chat.UserBubble
import com.suhel.llamabro.demo.designsystem.patterns.chat.VoiceClip
import com.suhel.llamabro.demo.designsystem.patterns.models.FitLevel
import com.suhel.llamabro.demo.designsystem.patterns.models.FitSymbol
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The shared components at large font and in tight space: the name wins, a label
 * that can't fit ellipsises, a notice is one plain line with its action.
 */
@RunWith(AndroidJUnit4::class)
class LargeTextAndNoticeTest {
    @get:Rule
    val rule = createComposeRule()

    private fun show(fontScale: Float = 1f, content: @Composable () -> Unit) {
        rule.setContent {
            val density = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(density.density, fontScale)) {
                DemoTheme(ThemeMode.Light, content)
            }
        }
    }

    private fun SemanticsNodeInteraction.layout(): TextLayoutResult {
        val results = mutableListOf<TextLayoutResult>()
        val action = fetchSemanticsNode().config.getOrNull(SemanticsActions.GetTextLayoutResult)
        action?.action?.invoke(results)
        return results.single()
    }

    private fun TextLayoutResult.ellipsised(): Boolean = (0 until lineCount).any { isLineEllipsized(it) }

    @Test
    fun largeTextStartsAtOnePointThree() {
        var at129 = true
        var at130 = false
        rule.setContent {
            CompositionLocalProvider(LocalDensity provides Density(1f, 1.29f)) { at129 = isLargeText() }
            CompositionLocalProvider(LocalDensity provides Density(1f, 1.3f)) { at130 = isLargeText() }
        }
        rule.waitForIdle()
        assertFalse(at129)
        assertTrue(at130)
    }

    private fun showNavRow(fontScale: Float) =
        show(fontScale) {
            // as wide as the drawer leaves it on a 360 dp phone
            Box(Modifier.width(296.dp)) {
                NavRow(DemoIcons.Models, "Models", onClick = {}, Modifier.testTag("row"), note = "3 on this phone")
            }
        }

    // the row speaks as one node, so its words have no nodes of their own: its height says they are stacked
    @Test
    fun atLargeFontANavRowPutsItsNoteUnderTheWholeTitleAndSpeaksTheSame() {
        showNavRow(fontScale = 2f)
        val row = rule.onNodeWithTag("row").getBoundsInRoot()
        // two lines of words, the title's and the note's, with a line's space around them
        assertTrue("the row is ${row.height}", row.height > 72.dp)
        rule.onNodeWithContentDescription("Models, 3 on this phone").assertHasClickAction()
    }

    @Test
    fun belowLargeFontANavRowIsOneTouchTargetTall() {
        showNavRow(fontScale = 1f)
        assertEquals(DemoSize.target, rule.onNodeWithTag("row").getBoundsInRoot().height)
    }

    @Test
    fun atLargeFontANavRowWithNoNoteIsStillATouchTarget() {
        show(fontScale = 1.3f) { NavRow(DemoIcons.Library, "Library", onClick = {}, Modifier.testTag("row")) }
        assertTrue(rule.onNodeWithTag("row").getBoundsInRoot().height >= DemoSize.target)
    }

    @Test
    fun aNoticeShowsItsActionAndCallsIt() {
        var tapped = 0
        show { Notice("Couldn't reach Hugging Face.", action = TextAction("Try again") { tapped++ }) }
        rule.onNodeWithText("Couldn't reach Hugging Face.").assertExists()
        rule.onNodeWithText("Try again").performClick()
        assertEquals(1, tapped)
    }

    @Test
    fun aNoticesActionIsUnderlinedTextNotAnOutlinedButton() {
        show { Notice("Couldn't reach Hugging Face.", action = TextAction("Try again") {}) }
        assertEquals(
            TextDecoration.Underline,
            rule
                .onNodeWithText("Try again")
                .layout()
                .layoutInput.style.textDecoration,
        )
        assertEquals(DemoSize.button, rule.onNode(hasClickAction() and hasText("Try again")).getBoundsInRoot().height)
    }

    @Test
    fun aNoticesLeadIsTheOnlyPartInTheDangerInkAndTheTextFollowsAfterASpace() {
        show { Notice("It has no text.", lead = "Couldn't add Scan.pdf.") }
        val painted =
            rule
                .onNodeWithText("Couldn't add Scan.pdf. It has no text.")
                .layout()
                .layoutInput.text.spanStyles
        assertEquals(1, painted.size)
        assertEquals(LightDemoColors.danger, painted.single().item.color)
        assertEquals(0, painted.single().start)
        assertEquals("Couldn't add Scan.pdf.".length, painted.single().end)
    }

    @Test
    fun aNoticeWithNoLeadHasNoDangerInk() {
        show { Notice("Couldn't reach Hugging Face.") }
        val painted =
            rule
                .onNodeWithText("Couldn't reach Hugging Face.")
                .layout()
                .layoutInput.text.spanStyles
        assertTrue(painted.isEmpty())
    }

    @Test
    fun aSectionLabelIsSentenceCaseInTheSoftInk() {
        show { SectionLabel("On this phone") }
        val style =
            rule
                .onNodeWithText("On this phone")
                .layout()
                .layoutInput.style
        assertEquals(LightDemoColors.soft, style.color)
        assertEquals(DemoType.quietLabel.fontSize, style.fontSize)
    }

    @Test
    fun aNoticeWithoutAnActionIsJustTheLine() {
        show { Notice("No models match.") }
        rule.onNodeWithText("No models match.").assertExists()
    }

    @Test
    fun atTwiceTheFontARowKeepsItsWholeTitleAndPutsTheRestUnderIt() {
        show(fontScale = 2f) {
            ListRow(
                "Qwen3.5 0.8B",
                trailing = "Used today",
                end = { EdgeChip("Default") },
            )
        }
        val title = rule.onNodeWithText("Qwen3.5 0.8B")
        assertFalse("the title is cut", title.layout().ellipsised())
        val titleBounds = title.getBoundsInRoot()
        val trailing = rule.onNodeWithText("Used today").getBoundsInRoot()
        val chip = rule.onNodeWithText("Default").getBoundsInRoot()
        assertTrue("the trailing text sits under the title", trailing.top >= titleBounds.bottom)
        assertTrue("the chip sits under the title", chip.top >= titleBounds.bottom)
    }

    @Test
    fun atNormalSizeATitleThatFitsBesideTheTrailingTextSharesItsLine() {
        show {
            ListRow("Qwen3.5 0.8B", trailing = "Used today")
        }
        val title = rule.onNodeWithText("Qwen3.5 0.8B").getBoundsInRoot()
        val trailing = rule.onNodeWithText("Used today").getBoundsInRoot()
        assertTrue("one line", trailing.top < title.bottom)
        assertTrue("trailing at the end", trailing.left > title.right)
    }

    @Test
    fun atNormalSizeALongTitleWrapsWithTheTrailingTextBesideIt() {
        val name = "A rather long model name that needs the row"
        show {
            ListRow(name, Modifier.width(320.dp), trailing = "Used yesterday")
        }
        val title = rule.onNodeWithText(name)
        val layout = title.layout()
        assertTrue("the title wraps", layout.lineCount >= 2)
        assertFalse("the title is cut", layout.ellipsised())
        val titleBounds = title.getBoundsInRoot()
        val trailing = rule.onNodeWithText("Used yesterday").getBoundsInRoot()
        assertTrue("the trailing text stays beside", trailing.left >= titleBounds.right)
        assertTrue("on the title's lines", trailing.top < titleBounds.bottom)
    }

    @Test
    fun atTwiceTheFontATrailingTextMovesUnderTheTitle() {
        show(fontScale = 2f) { ListRow("Context length", trailing = "8,192") }
        val title = rule.onNodeWithText("Context length").getBoundsInRoot()
        assertTrue(rule.onNodeWithText("8,192").getBoundsInRoot().top >= title.bottom)
    }

    @Test
    fun atTwiceTheFontASwitchStaysAtTheEnd() {
        show(fontScale = 2f) {
            ListRow(
                "Keep the model loaded",
                control = { Switch(checked = true, onCheckedChange = {}, Modifier.testTag("switch")) },
            )
        }
        val title = rule.onNodeWithText("Keep the model loaded")
        assertFalse("the title is cut", title.layout().ellipsised())
        val titleBounds = title.getBoundsInRoot()
        val control = rule.onNodeWithTag("switch").getBoundsInRoot()
        assertTrue("the switch is at the end", control.left >= titleBounds.right)
        assertTrue("on the title's line", control.top < titleBounds.bottom)
    }

    @Test
    fun aQuietButtonWithALongLabelEllipsises() {
        show {
            QuietButton(
                "Reset every setting of this model to its defaults",
                onClick = {},
                Modifier.width(120.dp),
            )
        }
        val label = rule.onNodeWithText("Reset every setting of this model to its defaults")
        assertTrue(label.layout().ellipsised())
    }

    @Test
    fun anEdgeChipWithALongLabelEllipsises() {
        show { EdgeChip("Recommended for this phone", Modifier.width(60.dp)) }
        assertTrue(rule.onNodeWithText("Recommended for this phone").layout().ellipsised())
    }

    @Test
    fun theButtonsShareOneHeight() {
        show {
            androidx.compose.foundation.layout.Column {
                PrimaryButton("Start a chat", onClick = {}, Modifier.testTag("primary"))
                QuietButton("Remove", onClick = {}, Modifier.testTag("danger"), QuietButtonStyle.Danger)
                QuietButton("Unload", onClick = {}, Modifier.testTag("quiet"))
            }
        }
        for (tag in listOf("primary", "danger", "quiet")) {
            assertEquals(tag, DemoSize.button, rule.onNodeWithTag(tag).getBoundsInRoot().height)
        }
    }

    /** A link under text starts where the text does (docs/design/design-system.md, rule 13). */
    @Test
    fun atLargeTextANoticesLinkStartsWhereItsWordsDo() {
        show(fontScale = 2f) { Notice("No chat models on this phone yet.", action = TextAction("Get a model") {}) }
        val words = rule.onNodeWithText("No chat models on this phone yet.").getBoundsInRoot()
        val link = rule.onNodeWithText("Get a model", useUnmergedTree = true).getBoundsInRoot()
        assertTrue("the link is under the words", link.top >= words.bottom)
        assertEquals(words.left.value, link.left.value, 0.5f)
    }

    /** Rules 6 and 13: the note keeps its width, and its link is under it on its edge. */
    @Test
    fun atLargeTextANotesLinkIsUnderItWhereItStarts() {
        show(fontScale = 2f) { SectionNote("A new key disconnects.", action = TextAction("New key") {}) }
        val words = rule.onNodeWithText("A new key disconnects.").getBoundsInRoot()
        val link = rule.onNodeWithText("New key", useUnmergedTree = true).getBoundsInRoot()
        assertTrue("the link is under the words", link.top >= words.bottom)
        assertEquals(words.left.value, link.left.value, 0.5f)
    }

    @Test
    fun atLargeTextASectionLabelPutsItsActionUnderTheLabel() {
        show(fontScale = 2f) { SectionLabel("Suggested for this phone", action = TextAction("What's a model?") {}) }
        val label = rule.onNodeWithText("Suggested for this phone")
        assertFalse("the label is cut", label.layout().ellipsised())
        val action = rule.onNodeWithText("What's a model?").getBoundsInRoot()
        assertTrue(action.top >= label.getBoundsInRoot().bottom)
        val words = rule.onNodeWithText("What's a model?", useUnmergedTree = true).getBoundsInRoot()
        assertEquals("it starts where the label does", label.getBoundsInRoot().left.value, words.left.value, 0.5f)
    }

    @Test
    fun theFitSymbolGrowsWithTheFont() {
        show(fontScale = 1.25f) { FitSymbol(FitLevel.Great, "Runs great", Modifier.testTag("fit")) }
        assertEquals(DemoSize.fitSymbol * 1.25f, rule.onNodeWithTag("fit").getBoundsInRoot().height)
    }

    @Test
    fun atTwiceTheFontTheFitSymbolIsCapped() {
        show(fontScale = 2f) { FitSymbol(FitLevel.Great, "Runs great", Modifier.testTag("fit")) }
        assertEquals(DemoSize.fitSymbolMax, rule.onNodeWithTag("fit").getBoundsInRoot().height)
    }

    @Test
    fun aSearchFieldKeepsItsSizeWhileItLoads() {
        var loading by mutableStateOf(false)
        show { SearchField("qwen", {}, "Search any model", Modifier.testTag("field"), loading = loading) }
        val idle = rule.onNodeWithTag("field").getBoundsInRoot()
        // the sweep never ends: step the clock by hand rather than wait for an idle that never comes
        rule.mainClock.autoAdvance = false
        loading = true
        rule.mainClock.advanceTimeBy(FRAMES_OF_SWEEP)
        assertEquals(idle, rule.onNodeWithTag("field").getBoundsInRoot())
    }

    private companion object {
        const val FRAMES_OF_SWEEP = 500L
    }

    @Test
    fun aStatusPillIsOneLine() {
        show { StatusPill("On this phone", Modifier.width(48.dp)) }
        val pill = rule.onNodeWithText("On this phone").layout()
        assertEquals(1, pill.lineCount)
        assertTrue(pill.ellipsised())
    }

    @Test
    fun atTwiceTheFontASliderTitleWrapsRatherThanCut() {
        // the chat's sampling sheet at 2x: "Presence penalty" beside its value on a sheet card's 294 dp
        show(fontScale = 2f) {
            SliderRow(
                "Presence penalty",
                1.5f,
                { "%.1f".format(it) },
                0f..2f,
                steps = 0,
                onValueChange = {},
                modifier = Modifier.width(294.dp),
                note = "Model default",
            )
        }
        assertFalse(rule.onNodeWithText("Presence penalty").layout().ellipsised())
    }

    @Test
    fun atTwiceTheFontALimitLinesActionMovesUnderTheLine() {
        // beside the line at 2x the action left the words a column a few letters wide, breaking them mid-word
        val line = "Qwen3.5 4B is using more memory than was free. Android may close apps in the background."
        show(fontScale = 2f) {
            LimitLine(
                line,
                TextAction("Smaller size") {},
                modifier = Modifier.width(328.dp),
                secondAction = TextAction("New chat") {},
                onDismiss = {},
            )
        }
        val text = rule.onNodeWithText(line).getBoundsInRoot()
        val main = rule.onNodeWithText("Smaller size", useUnmergedTree = true).getBoundsInRoot()
        val second = rule.onNodeWithText("New chat", useUnmergedTree = true).getBoundsInRoot()
        assertTrue("under the words", main.top >= text.bottom)
        assertTrue("the main one first", second.top >= main.bottom)
        assertEquals("where the words start", text.left.value, main.left.value, 1f)
        assertEquals("where the words start", text.left.value, second.left.value, 1f)
        val close = rule.onNodeWithContentDescription("Dismiss").getBoundsInRoot()
        assertTrue("beside the words", close.left >= text.right && close.top < text.bottom)
    }

    /** The length and the time are under the sound and whole, at every size, whether or not they would fit beside. */
    @Test
    fun aVoiceMessagesTimeKeepsItsPlaceAndIsWhole() {
        var scale by mutableFloatStateOf(1f)
        val sent = "10:41 PM"
        rule.setContent {
            CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, scale)) {
                DemoTheme(ThemeMode.Light) {
                    val clip = VoiceClip(List(40) { 0.5f }, "12:05")
                    UserBubble("", Modifier.width(320.dp), time = sent, voice = clip)
                }
            }
        }
        for (each in listOf(1f, 2f)) {
            scale = each
            rule.waitForIdle()
            val sound = rule.onNodeWithContentDescription("Voice message, 12:05").getBoundsInRoot()
            val time = rule.onNodeWithText(sent)
            val at = time.getBoundsInRoot()
            assertTrue("under the sound at $each", at.top >= sound.bottom)
            assertEquals("ends where a bubble's words do, at $each", 320f - 16f, at.right.value, 1f)
            val words = time.layout()
            assertEquals("its words too, at $each", words.size.width.toFloat(), words.getLineRight(0), 2f)
            assertEquals("on one line at $each", 1, words.lineCount)
            assertEquals("whole at $each", false, words.hasVisualOverflow)
        }
    }

    /** What the person sends has its time at the end, and a reply at the start. */
    @Test
    fun aMessagesTimeIsOnItsOwnSide() {
        show {
            Column(Modifier.width(320.dp)) {
                UserBubble("How do I reverse a list in Kotlin, and keep the first one?", time = "9:39")
                ModelBubble({ Text("Use asReversed() for a view, or reversed() for a copy.") }, time = "9:40")
            }
        }
        assertEquals(
            320f - 16f,
            rule
                .onNodeWithText("9:39")
                .getBoundsInRoot()
                .right.value,
            1f,
        )
        assertEquals(
            16f,
            rule
                .onNodeWithText("9:40")
                .getBoundsInRoot()
                .left.value,
            1f,
        )
    }
}
