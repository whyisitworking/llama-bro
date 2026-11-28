package com.suhel.llamabro.demo.designsystem.patterns.voice

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.suhel.llamabro.demo.designsystem.foundation.DemoTheme
import com.suhel.llamabro.demo.designsystem.foundation.LocalAnimatorDurationScale
import com.suhel.llamabro.demo.designsystem.foundation.ThemeMode
import com.suhel.llamabro.demo.designsystem.patterns.chat.LimitLine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** The voice view (D191): one mic switch, the logo that stops the reply, the line and the hint, at any size. */
@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "w360dp-h780dp-xhdpi")
class VoiceViewTest {
    @get:Rule
    val rule = createComposeRule()

    private var micCalls = mutableListOf<Boolean>()
    private var stops = 0
    private val actions = VoiceViewActions({}, { micCalls += it }, { stops++ })

    private fun state(
        phase: VoicePhase,
        micOn: Boolean = true,
        mutedBy: MicOff? = if (micOn) null else MicOff.You,
        hearing: Boolean = false,
        caption: String = "",
    ) = VoiceViewState("Model", "female", phase, mutedBy = mutedBy, hearing = hearing, caption = caption)

    private fun show(state: VoiceViewState, fontScale: Float = 1f) {
        rule.setContent {
            val density = LocalDensity.current
            CompositionLocalProvider(
                LocalDensity provides Density(density.density, fontScale),
                LocalAnimatorDurationScale provides 0f,
            ) {
                DemoTheme(ThemeMode.Light) { Box(Modifier.fillMaxSize()) { VoiceView(state, actions) } }
            }
        }
    }

    /** The view in [first], and a way to move it to another state in the same composition. */
    private fun showChanging(first: VoiceViewState, fontScale: Float = 1f): (VoiceViewState) -> Unit {
        var current by mutableStateOf(first)
        rule.setContent {
            val density = LocalDensity.current
            CompositionLocalProvider(
                LocalDensity provides Density(density.density, fontScale),
                LocalAnimatorDurationScale provides 0f,
            ) {
                DemoTheme(ThemeMode.Light) { VoiceView(current, actions) }
            }
        }
        return { next -> rule.runOnIdle { current = next } }
    }

    private val isSwitch = SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Switch)

    @Test
    fun theMicIsASwitchNamedMicrophoneWithItsState() {
        var on by mutableStateOf(true)
        rule.setContent {
            CompositionLocalProvider(LocalAnimatorDurationScale provides 0f) {
                DemoTheme(ThemeMode.Light) { VoiceView(state(VoicePhase.Listening, micOn = on), actions) }
            }
        }
        val mic = rule.onNodeWithContentDescription("Microphone")
        mic.assert(isSwitch).assertIsOn()
        mic.assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "On"))
        assertEquals(
            "Mute",
            mic
                .fetchSemanticsNode()
                .config
                .getOrNull(SemanticsActions.OnClick)
                ?.label,
        )
        mic.performClick()
        assertEquals(listOf(false), micCalls)

        rule.runOnIdle { on = false }
        mic.assert(isSwitch).assertIsOff()
        mic.assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "Off"))
        assertEquals(
            "Unmute",
            mic
                .fetchSemanticsNode()
                .config
                .getOrNull(SemanticsActions.OnClick)
                ?.label,
        )
        mic.performClick()
        assertEquals(listOf(false, true), micCalls)
    }

    @Test
    fun theLlamaStopsTheReplyOnlyWhileTheModelThinksOrSpeaks() {
        val move = showChanging(state(VoicePhase.Thinking))
        for (phase in listOf(VoicePhase.Thinking, VoicePhase.Speaking)) {
            stops = 0
            move(state(phase))
            rule.onNodeWithContentDescription("Stop the reply").performClick()
            assertEquals("$phase", 1, stops)
            rule.onAllNodes(hasClickAction()).assertCountEquals(3) // close, the llama, the mic
        }
    }

    @Test
    fun atOtherTimesTheLlamaIsDecorationAndNoStopIsOffered() {
        val move = showChanging(state(VoicePhase.Opening))
        for (phase in listOf(VoicePhase.Opening, VoicePhase.Listening, VoicePhase.Idle)) {
            move(state(phase, micOn = phase != VoicePhase.Idle))
            rule.onAllNodesWithContentDescription("Stop the reply").assertCountEquals(0)
            rule.onAllNodes(hasClickAction()).assertCountEquals(2) // close, the mic
        }
    }

    @Test
    fun thereIsNoSwitchButTheMicAndNoStopButton() {
        show(state(VoicePhase.Speaking))
        rule.onAllNodes(isSwitch).assertCountEquals(1)
        rule.onAllNodesWithContentDescription("Hands-free").assertCountEquals(0)
        rule.onAllNodesWithContentDescription("Stop").assertCountEquals(0)
        rule.onAllNodesWithContentDescription("Start talking").assertCountEquals(0)
    }

    @Test
    fun eachStateShowsItsLineAndHint() {
        val cases =
            listOf(
                state(VoicePhase.Opening) to ("Starting" to "Listening starts in a moment"),
                state(VoicePhase.Opening, micOn = false) to ("Starting" to "Tap the mic to talk"),
                state(VoicePhase.Listening) to ("Listening" to "Talk, then pause to send"),
                state(VoicePhase.Listening, hearing = true) to ("Listening" to "Pause to send"),
                state(VoicePhase.Thinking) to ("Thinking" to "Tap the llama to stop"),
                state(VoicePhase.Speaking) to ("Speaking" to "Talk or tap the llama to interrupt"),
                state(VoicePhase.Speaking, micOn = false) to ("Speaking" to "Tap the llama to stop"),
                state(VoicePhase.Idle, micOn = false) to ("Muted" to "Tap the mic to talk"),
                state(VoicePhase.Idle, micOn = false, mutedBy = MicOff.Quiet) to
                    ("Muted: nothing said for 2 minutes" to "Tap the mic to talk"),
                state(VoicePhase.Idle, micOn = false, mutedBy = MicOff.Noise) to
                    ("Muted: too noisy to hear you" to "Tap the mic to talk"),
                state(VoicePhase.Idle, micOn = false, mutedBy = MicOff.Problem) to
                    ("Not listening" to "Tap the mic to talk"),
            )
        val move = showChanging(cases.first().first)
        for ((s, words) in cases) {
            move(s)
            rule.onNodeWithText(words.first).assertIsDisplayed()
            rule.onNodeWithText(words.second).assertIsDisplayed()
        }
    }

    @Test
    fun atTwiceTheFontTheMicAndTheWholeHintStayOnScreen() {
        val caption = "The lighthouse keeper discovers a bottle. ".repeat(6) + "He reads the note."
        show(state(VoicePhase.Speaking, caption = caption), fontScale = 2f)
        val root = rule.onRoot().fetchSemanticsNode().boundsInRoot
        for (node in listOf(
            rule.onNodeWithContentDescription("Microphone"),
            rule.onNodeWithText("Talk or tap the llama to interrupt"),
        )) {
            node.assertIsDisplayed()
            val bounds = node.fetchSemanticsNode().boundsInRoot
            assertTrue("$bounds in $root", bounds.top >= root.top && bounds.bottom <= root.bottom)
            assertTrue("$bounds in $root", bounds.left >= root.left && bounds.right <= root.right)
        }
    }

    /** The caption's lines, as it laid them out. */
    private fun SemanticsNode.lines(): TextLayoutResult {
        val results = mutableListOf<TextLayoutResult>()
        config.getOrNull(SemanticsActions.GetTextLayoutResult)?.action?.invoke(results)
        return results.single()
    }

    /** The caption shows whole lines: its room starts at a line's top, and what the scroll hid ends there too. */
    private fun assertWholeLines(node: SemanticsNode) {
        val lines = node.lines()
        val hidden = lines.size.height - node.boundsInRoot.height
        val scrolled = node.config[SemanticsProperties.VerticalScrollAxisRange]
        val tops = (0 until lines.lineCount).map { lines.getLineTop(it) }
        assertTrue(
            "the room starts at a line's top: hidden $hidden of $tops",
            tops.any {
                kotlin.math.abs(it - hidden) <=
                    1f
            },
        )
        assertEquals("scrolled to the end", scrolled.maxValue(), scrolled.value(), 0.5f)
        assertEquals("what is hidden is whole lines", hidden, scrolled.value(), 1f)
    }

    @Test
    fun atTwiceTheFontTheReplyKeepsItsLastLinesInFull() {
        val caption =
            "The lighthouse keeper discovers a bottle with a message inside. He reads it, and the keeper realizes " +
                "the message is a warning about a storm coming tonight. He lights the lamp early and rings the bell."
        val asked =
            VoiceViewState(
                "Model",
                "female",
                VoicePhase.Speaking,
                userWords = "Tell me a story about a lighthouse?",
                caption = caption,
            )
        show(asked, fontScale = 2f)
        val root = rule.onRoot().fetchSemanticsNode().boundsInRoot
        val node = rule.onNodeWithTag(VOICE_CAPTION_TAG).fetchSemanticsNode()
        val bounds = node.boundsInRoot
        val lines = node.lines()
        // three whole lines at least: the first fades, the last two are in full
        val last3 = lines.getLineBottom(lines.lineCount - 1) - lines.getLineTop(lines.lineCount - 3)
        assertTrue("room for three lines: ${bounds.height} of $last3", bounds.height >= last3 - 1f)
        assertTrue("in the window: $bounds in $root", bounds.top >= root.top && bounds.bottom <= root.bottom)
        val mic = rule.onNodeWithContentDescription("Microphone").fetchSemanticsNode().boundsInRoot
        assertTrue("above the mic: $bounds, $mic", bounds.bottom <= mic.top)
        assertWholeLines(node)
    }

    @Test
    @Config(qualifiers = "w780dp-h360dp-xhdpi")
    fun inAShortWindowTheReplyIsShownInWholeLines() {
        val caption =
            "The lighthouse keeper discovers a bottle with a message inside. He reads it, and the keeper realizes " +
                "the message is a warning about a storm coming tonight. He lights the lamp early and rings the bell."
        show(VoiceViewState("Model", "female", VoicePhase.Speaking, userWords = "Tell me a story?", caption = caption))
        val node = rule.onNodeWithTag(VOICE_CAPTION_TAG).fetchSemanticsNode()
        assertTrue(
            "scrolled, so that the top of the reply is cut",
            node.config[SemanticsProperties.VerticalScrollAxisRange].value() > 0f,
        )
        assertWholeLines(node)
    }

    private val longCaption =
        "The lighthouse keeper discovers a bottle with a message inside. He reads it, and the keeper realizes the " +
            "message is a warning about a storm coming tonight. He lights the lamp early and rings the bell."

    /** The states that must not move the logo or the mic: with a notice, with words, with a caption streaming. */
    private fun states(): List<Pair<VoiceViewState, Boolean>> =
        listOf(
            state(VoicePhase.Listening) to false,
            state(VoicePhase.Listening, hearing = true) to false,
            VoiceViewState("Model", "female", VoicePhase.Thinking, userWords = "Tell me a story about a lighthouse?") to
                false,
            state(VoicePhase.Speaking, caption = "He reads") to false,
            state(VoicePhase.Speaking, caption = longCaption) to false,
            state(VoicePhase.Speaking, micOn = false, caption = longCaption) to false,
            state(VoicePhase.Idle, micOn = false) to false,
            state(VoicePhase.Idle, micOn = false, mutedBy = MicOff.Problem) to true,
        )

    /** Shows each of [states] in turn, in one composition at [fontScale], and gives [where] of [tag] in each. */
    private fun whereIn(
        tag: String,
        fontScale: Float,
        where: (SemanticsNode) -> Float,
        byDescription: Boolean = false,
    ): List<Float> {
        var current by mutableStateOf(states().first())
        rule.setContent {
            val density = LocalDensity.current
            CompositionLocalProvider(
                LocalDensity provides Density(density.density, fontScale),
                LocalAnimatorDurationScale provides 0f,
            ) {
                DemoTheme(ThemeMode.Light) {
                    VoiceView(
                        current.first,
                        actions,
                        notice = if (current.second) ({ LimitLine("Voice couldn't start.", null) }) else null,
                    )
                }
            }
        }
        return states().map { next ->
            rule.runOnIdle { current = next }
            val node = if (byDescription) rule.onNodeWithContentDescription(tag) else rule.onNodeWithTag(tag)
            where(node.fetchSemanticsNode())
        }
    }

    private fun assertAllEqual(what: String, tops: List<Float>) {
        assertTrue("$what: $tops", tops.all { kotlin.math.abs(it - tops.first()) <= 0.5f })
    }

    @Test
    fun atTwiceTheFontTheLogoStaysPutWhileTheVoiceIsNotYetKnown() {
        val opening = VoiceViewState("Model", null, VoicePhase.Opening)
        val listening = VoiceViewState("Model", "female", VoicePhase.Listening)
        val problem = VoiceViewState("Model", null, VoicePhase.Idle, mutedBy = MicOff.Problem)
        val move = showChanging(opening, fontScale = 2f)
        val tops =
            listOf(opening, listening, problem).map {
                move(it)
                if (it.voice == null) {
                    // alone, the title is centred on the close button
                    val title =
                        rule
                            .onNodeWithText("Model")
                            .fetchSemanticsNode()
                            .boundsInRoot.center.y
                    val close =
                        rule
                            .onNodeWithContentDescription(
                                "Close voice mode",
                            ).fetchSemanticsNode()
                            .boundsInRoot.center.y
                    assertEquals("title and close button share a centre", close, title, 1f)
                }
                rule
                    .onNodeWithTag(VOICE_LOGO_TAG)
                    .fetchSemanticsNode()
                    .boundsInRoot.top
            }
        assertAllEqual("logo", tops)
        // the line that is not there yet is not laid out, so not read out either
        rule.onAllNodesWithText("Voice:", substring = true).assertCountEquals(0)
    }

    @Test
    fun aCaptionReplacedByAShorterOneIsLaidOutAgainstItsOwnLines() {
        val move = showChanging(state(VoicePhase.Speaking, caption = longCaption.repeat(3)))
        move(state(VoicePhase.Speaking, caption = "Hi there. Ok"))
        rule.onNodeWithTag(VOICE_CAPTION_TAG).assertIsDisplayed()
    }

    @Test
    fun theLogoIsWhereItIsInEveryStateAtThisSize() =
        assertAllEqual("logo", whereIn(VOICE_LOGO_TAG, 1f, { it.boundsInRoot.top }))

    @Test
    @Config(qualifiers = "w360dp-h560dp-xhdpi")
    fun theLogoIsWhereItIsInEveryStateOnAShortPhone() =
        assertAllEqual("logo", whereIn(VOICE_LOGO_TAG, 1f, { it.boundsInRoot.top }))

    @Test
    @Config(qualifiers = "w200dp-h780dp-xhdpi")
    fun theLogoIsWhereItIsInEveryStateOnANarrowOne() =
        assertAllEqual("logo", whereIn(VOICE_LOGO_TAG, 1f, { it.boundsInRoot.top }))

    @Test
    @Config(qualifiers = "w200dp-h780dp-xhdpi")
    fun theMicIsWhereItIsInEveryStateOnANarrowPhoneWhereTheHintsWrap() =
        assertAllEqual("mic", whereIn("Microphone", 1f, { it.boundsInRoot.top }, byDescription = true))

    @Test
    fun theMicIsWhereItIsInEveryStateAtALargerFont() =
        assertAllEqual("mic", whereIn("Microphone", 1.6f, { it.boundsInRoot.top }, byDescription = true))

    @Test
    @Config(qualifiers = "w360dp-h520dp-xhdpi")
    fun whenNothingFitsTheColumnScrollsAndNothingIsDrawnOverAnything() {
        val notice = @Composable { LimitLine("Voice couldn't start.", null) }
        rule.setContent {
            val density = LocalDensity.current
            CompositionLocalProvider(
                LocalDensity provides Density(density.density, 2f),
                LocalAnimatorDurationScale provides 0f,
            ) {
                DemoTheme(ThemeMode.Light) {
                    VoiceView(
                        VoiceViewState(
                            "Model",
                            "female",
                            VoicePhase.Idle,
                            note = "Voice starts fresh: it doesn't see the messages above.",
                            userWords = "Tell me a story about a lighthouse?",
                            caption = longCaption,
                            mutedBy = MicOff.Problem,
                        ),
                        actions,
                        notice = notice,
                    )
                }
            }
        }

        // where each is laid out, scrolled to or not: bounds in the root are cut to the window, a position is not
        fun laid(node: SemanticsNode) = node.positionInRoot.y to node.positionInRoot.y + node.size.height
        val logo = laid(rule.onNodeWithTag(VOICE_LOGO_TAG).fetchSemanticsNode())
        val line = laid(rule.onNodeWithText("Not listening").fetchSemanticsNode())
        val noticed = laid(rule.onNodeWithText("Voice couldn't start.").fetchSemanticsNode())
        val mic = laid(rule.onNodeWithContentDescription("Microphone").fetchSemanticsNode())
        assertTrue("the line is under the logo: $logo, $line", logo.second <= line.first)
        assertTrue("the notice is under the line: $line, $noticed", line.second <= noticed.first)
        assertTrue("the mic is under the notice: $noticed, $mic", noticed.second <= mic.first)
        // and it can be reached: the column is taller than the window and scrolls
        val root = rule.onRoot().fetchSemanticsNode().boundsInRoot
        assertTrue("the mic is past the window until it is scrolled to: $mic in $root", mic.second > root.bottom)
    }

    @Test
    fun aLongQuestionIsCutAtWholeWordsAfterAnEllipsisAgainstTheFirst() {
        val asked = "Can you tell me a short story about a lighthouse keeper who finds a message in a bottle?"
        show(VoiceViewState("Model", "female", VoicePhase.Thinking, userWords = asked))
        val shown =
            rule
                .onAllNodes(hasText("…", substring = true))
                .fetchSemanticsNodes()
                .single()
                .config[SemanticsProperties.Text]
                .single()
                .text
        assertTrue("an ellipsis, then a word: $shown", shown.startsWith("…") && shown[1].isLetter())
        val rest = shown.removePrefix("…")
        assertTrue("the end of the question: $shown", asked.endsWith(rest))
        assertEquals("starting at a word: $shown", ' ', asked[asked.length - rest.length - 1])
    }

    @Test
    fun theCutKeepsTheLastWordsThatFitAndSaysNothingWhenItAllFits() {
        assertEquals("a b c", cutAtWords("a b c") { it.length <= 5 })
        assertEquals("…b c", cutAtWords("a b c") { it.length <= 4 })
        assertEquals("…c", cutAtWords("a b c") { it.length <= 2 })
        assertEquals("…c", cutAtWords("a b c") { false })
    }

    @Test
    fun theCutBreaksAtANewlineAsAtASpace() {
        assertEquals("…b c", cutAtWords("a\nb c") { it.length <= 4 })
        assertEquals("…c", cutAtWords("a b\n\nc") { it.length <= 2 })
    }

    @Test
    @Config(qualifiers = "w360dp-h560dp-xhdpi")
    fun aShortPhoneWithANoticeAtALargerFontKeepsTheMicAndTheNoticeOnScreen() {
        val notice = @Composable { LimitLine("Voice couldn't start.", null) }
        rule.setContent {
            val density = LocalDensity.current
            CompositionLocalProvider(
                LocalDensity provides Density(density.density, 1.3f),
                LocalAnimatorDurationScale provides 0f,
            ) {
                DemoTheme(ThemeMode.Light) {
                    VoiceView(state(VoicePhase.Idle, micOn = false, mutedBy = MicOff.Problem), actions, notice = notice)
                }
            }
        }
        val root = rule.onRoot().fetchSemanticsNode().boundsInRoot
        val mic = rule.onNodeWithContentDescription("Microphone")
        mic.assertIsDisplayed()
        val bounds = mic.fetchSemanticsNode().boundsInRoot
        assertTrue("$bounds in $root", bounds.top >= root.top && bounds.bottom <= root.bottom)
        rule.onNodeWithText("Voice couldn't start.").assertIsDisplayed()
        // the notice takes the hint's place
        rule.onAllNodesWithText("Tap the mic to talk").assertCountEquals(0)
        val logo = rule.onNodeWithTag(VOICE_LOGO_TAG).fetchSemanticsNode().boundsInRoot
        assertTrue("the logo is in the window: $logo", logo.top >= root.top)
    }

    @Test
    @Config(qualifiers = "w360dp-h560dp-xhdpi")
    fun aShortPhoneKeepsTheMicAndTheWholeHint() {
        show(state(VoicePhase.Speaking, caption = "The keeper reads the note."), fontScale = 1.3f)
        val root = rule.onRoot().fetchSemanticsNode().boundsInRoot
        for (node in listOf(
            rule.onNodeWithContentDescription("Microphone"),
            rule.onNodeWithText("Talk or tap the llama to interrupt"),
        )) {
            node.assertIsDisplayed()
            val bounds = node.fetchSemanticsNode().boundsInRoot
            assertTrue("$bounds in $root", bounds.top >= root.top && bounds.bottom <= root.bottom)
        }
    }

    @Test
    @Config(qualifiers = "w780dp-h360dp-xhdpi")
    fun aShortWindowSetsTheLogoBesideTheWords() {
        show(state(VoicePhase.Speaking, caption = "The keeper reads the note."))
        val logo = rule.onNodeWithContentDescription("Stop the reply").fetchSemanticsNode().boundsInRoot
        val mic = rule.onNodeWithContentDescription("Microphone").fetchSemanticsNode().boundsInRoot
        assertTrue("$logo beside $mic", logo.right <= mic.left)
        rule.onNodeWithContentDescription("Microphone").assertIsDisplayed()
        rule.onNodeWithText("Talk or tap the llama to interrupt").assertIsDisplayed()
    }
}
