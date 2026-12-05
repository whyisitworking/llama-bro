package com.suhel.llamabro.demo.ui.settings

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.hasProgressBarRangeInfo
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.suhel.llamabro.demo.chat.KnobSource
import com.suhel.llamabro.demo.chat.SamplingLayers
import com.suhel.llamabro.demo.data.settings.CardSampling
import com.suhel.llamabro.demo.data.settings.Knob
import com.suhel.llamabro.demo.data.settings.Knobs
import com.suhel.llamabro.demo.designsystem.components.TypedValue
import com.suhel.llamabro.demo.designsystem.foundation.DemoTheme
import com.suhel.llamabro.demo.designsystem.foundation.ThemeMode
import com.suhel.llamabro.demo.text.english
import com.suhel.llamabro.demo.text.englishOrNull
import com.suhel.llamabro.demo.text.uiText
import com.suhel.llamabro.demo.ui.chat.ChatSamplingContent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * The sampling values on a model's page and in a chat's sheet: each says what it does, can be typed exactly and has its
 * own Reset once it is changed there.
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35], qualifiers = "w360dp-h2400dp")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class KnobRowsTest {
    @get:Rule val rule = createComposeRule()

    private val card = CardSampling(Knobs.of(Knob.Temperature to 1f, Knob.TopK to 20f))
    private var layers by mutableStateOf(SamplingLayers(card, Knobs.None))

    private fun showModel(fontScale: Float = 1f) =
        rule.setContent {
            val density = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(density.density, fontScale)) {
                DemoTheme(ThemeMode.Light) {
                    InferenceModelContent(
                        "Gemma",
                        layers,
                        onChange = { knob, value -> layers = layers.copy(model = layers.model.with(knob, value)) },
                        onReset = { layers = layers.copy(model = Knobs.None) },
                        onBack = {},
                    )
                }
            }
        }

    private fun showChat() =
        rule.setContent {
            DemoTheme(ThemeMode.Light) {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    ChatSamplingContent(
                        layers,
                        thinks = true,
                        onChange = { knob, value -> layers = layers.copy(chat = layers.chat.with(knob, value)) },
                        onReset = { layers = layers.copy(chat = Knobs.None) },
                    )
                }
            }
        }

    private fun type(value: String, text: String) {
        rule.onNodeWithContentDescription(value).performScrollTo().performClick()
        rule.onNode(hasSetTextAction()).performTextInput(text)
    }

    @Test fun everyValueSaysWhatItDoes() {
        showModel()
        for (knob in Knob.entries) rule.onNodeWithText(uiText(knob.meaning).english).assertExists()
    }

    @Test fun whoseTheDefaultsAreIsSaidOnce() {
        showModel()
        rule
            .onNodeWithText("Values you haven't changed are the model's defaults, or llama.cpp's where it has none.")
            .assertExists()
        rule.onAllNodesWithText("Model default").assertCountEquals(0)
        rule.onAllNodesWithText("llama.cpp default").assertCountEquals(0)
    }

    @Test fun theNoteUnderTheValuesIsTrueOfThem() {
        assertEquals(
            "Values you haven't changed are the model's defaults.",
            unchangedNote(setOf(KnobSource.Card, KnobSource.Model)).englishOrNull,
        )
        assertEquals(
            "Values you haven't changed are llama.cpp's defaults.",
            unchangedNote(setOf(KnobSource.Server)).englishOrNull,
        )
        assertNull(unchangedNote(setOf(KnobSource.Model, KnobSource.Chat)))
    }

    @Test fun aTypedValueIsKeptExactly() {
        showModel()
        type("Temperature, 1", "0.93")
        rule.onNodeWithText("Set").assertIsEnabled().performClick()
        assertEquals(0.93f, layers.model[Knob.Temperature])
        // stored and read back, it is still what was typed
        assertEquals(0.93f, Knobs.decode(layers.model.encode())[Knob.Temperature])
        rule.onNodeWithContentDescription("Temperature, 0.93").assertExists()
        rule.onNodeWithText("Changed").assertExists()
    }

    @Test fun theKeyboardsDoneSetsTheValue() {
        showModel()
        type("Top K, 20", "33")
        rule.onNode(hasSetTextAction()).performImeAction()
        assertEquals(33f, layers.model[Knob.TopK])
        rule.onAllNodesWithText("Set").assertCountEquals(0)
    }

    @Test fun textThatIsNoValueChangesNothingAndSaysWhy() {
        showModel()
        type("Temperature, 1", "2.5")
        rule.onNodeWithText("Type a number from 0 to 2.").assertExists()
        rule.onNodeWithText("Set").assertIsNotEnabled()
        rule.onNode(hasSetTextAction()).performImeAction()
        assertTrue(layers.model.isEmpty)
        rule.onNode(hasSetTextAction()).performTextReplacement("hot")
        rule.onNodeWithText("Type a number from 0 to 2.").assertExists()
        rule.onNodeWithText("Cancel").performClick()
        assertTrue(layers.model.isEmpty)
        rule.onNodeWithContentDescription("Temperature, 1").assertExists()
    }

    // as little room as a keyboard leaves
    @Test
    @Config(sdk = [35], qualifiers = "w360dp-h320dp")
    fun inLittleRoomAtTwiceTheFontTheReasonCancelAndSetCanBeReached() {
        showModel(fontScale = 2f)
        type("Temperature, 1", "2.5")
        for (text in listOf("Type a number from 0 to 2.", "Cancel", "Set")) {
            rule.onNodeWithText(text).performScrollTo().assertIsDisplayed()
        }
    }

    @Test fun typedTextKeepsTheSlidersLimits() {
        for (knob in Knob.entries) {
            val (least, most) = knob.limits.english.split(" to ")
            assertEquals(TypedValue.Number(knob.min), knob.typed(least))
            assertEquals(TypedValue.Number(knob.max), knob.typed(" $most "))
            for (text in listOf("", "x", "-1", "101", "1e9", "NaN", "1.2.3")) {
                assertTrue("${uiText(knob.label).english}: \"$text\"", knob.typed(text) is TypedValue.Refused)
            }
        }
        assertEquals(TypedValue.Number(0.95f), Knob.TopP.typed("0,95"))
        assertEquals(TypedValue.Refused("Type a whole number from 0 to 100."), Knob.TopK.typed("3.5"))
        assertEquals(TypedValue.Refused("Use 2 decimals at most."), Knob.MinP.typed("0.005"))
        assertEquals(TypedValue.Number(0.5f), Knob.MinP.typed("0.500"))
    }

    @Test fun topKRefusesASeparatorRatherThanReadItAsADecimalPoint() {
        for (text in listOf("1,000", "1.000", "10,0", "10.0")) {
            assertEquals(text, TypedValue.Refused("Type a whole number from 0 to 100."), Knob.TopK.typed(text))
        }
        assertEquals(TypedValue.Number(10f), Knob.TopK.typed("10"))
        assertEquals(TypedValue.Number(1.5f), Knob.Temperature.typed("1,5"))
    }

    @Test fun aValueOutsideTheSliderShowsItsNumberAndItsThumbAtTheNearestEnd() {
        layers = SamplingLayers(CardSampling(Knobs.of(Knob.TopK to 200f, Knob.Temperature to 0.001f)), Knobs.None)
        showModel()
        rule.onNodeWithContentDescription("Top K, 200").assertExists()
        rule.onNodeWithContentDescription("Temperature, 0.001").assertExists()
        rule
            .onNodeWithContentDescription("Top K")
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "200"))
            .assert(hasProgressBarRangeInfo(ProgressBarRangeInfo(100f, 0f..100f, 99)))
        layers = SamplingLayers(CardSampling(Knobs.of(Knob.TopK to 0f)), Knobs.None)
        rule.onNodeWithContentDescription("Top K, Off").assertExists()
        rule
            .onNodeWithContentDescription("Top K")
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "Off"))
            .assert(hasProgressBarRangeInfo(ProgressBarRangeInfo(0f, 0f..100f, 99)))
        layers = SamplingLayers(CardSampling(Knobs.of(Knob.TopK to -1f)), Knobs.None)
        rule.onNodeWithContentDescription("Top K, -1").assertExists()
        rule
            .onNodeWithContentDescription("Top K")
            .assert(hasProgressBarRangeInfo(ProgressBarRangeInfo(0f, 0f..100f, 99)))
    }

    @Test fun topKIsTurnedOffByTypingZeroOrWithTheSlider() {
        showModel()
        type("Top K, 20", "0")
        rule.onNodeWithText("Set").performClick()
        assertEquals(0f, layers.model[Knob.TopK])
        rule.onNodeWithContentDescription("Top K, Off").assertExists()
        layers = SamplingLayers(card, Knobs.None)
        rule
            .onNodeWithContentDescription("Top K")
            .performScrollTo()
            .performSemanticsAction(SemanticsActions.SetProgress) { it(0f) }
        assertEquals(0f, layers.model[Knob.TopK])
        rule.onNodeWithContentDescription("Top K, Off").assertExists()
    }

    @Test fun onlyAChangedValueHasItsOwnReset() {
        layers = SamplingLayers(card, Knobs.of(Knob.Temperature to 0.5f, Knob.MinP to 0.2f))
        showModel()
        rule.onAllNodesWithText("Reset").assertCountEquals(2)
        rule.onNodeWithContentDescription("Reset Temperature").performScrollTo().performClick()
        assertEquals(Knobs.of(Knob.MinP to 0.2f), layers.model)
        rule.onAllNodesWithContentDescription("Reset Temperature").assertCountEquals(0)
        rule.onNodeWithContentDescription("Temperature, 1").assertExists()
    }

    @Test fun inAChatOnlyItsOwnValuesResetAndGoBackToTheModels() {
        layers = SamplingLayers(card, Knobs.of(Knob.Temperature to 0.5f, Knob.TopK to 30f), Knobs.of(Knob.TopK to 40f))
        showChat()
        rule.onNodeWithText("The model's setting").assertExists()
        rule.onAllNodesWithText("Reset").assertCountEquals(1)
        rule.onNodeWithContentDescription("Reset Top K").performScrollTo().performClick()
        assertTrue(layers.chat.isEmpty)
        rule.onNodeWithContentDescription("Top K, 30").assertExists()
        type("Temperature, 0.5", "0.61")
        rule.onNodeWithText("Set").performClick()
        assertEquals(0.61f, layers.chat[Knob.Temperature])
        assertEquals(0.5f, layers.model[Knob.Temperature])
    }

    @Test fun theResetLinkStartsOnTheNotesLine() {
        layers = SamplingLayers(card, Knobs.of(Knob.Temperature to 0.5f))
        showModel(fontScale = 2f)
        val note = rule.onNodeWithText("Values you haven't changed", substring = true).getBoundsInRoot()
        val link = rule.onNodeWithText("Reset to the model's defaults", useUnmergedTree = true)
        assertEquals(note.left.value, link.getBoundsInRoot().left.value, 1f)
        val layout = link.fetchSemanticsNode().textLayout()
        assertEquals("it wraps", 2, layout.lineCount)
        assertEquals("the second line starts with the first", 0f, layout.getLineLeft(1), 1f)
        assertEquals(layout.getLineLeft(0), layout.getLineLeft(1), 1f)
    }

    @Test fun theModesSwitchSaysItShowsValues() {
        layers = SamplingLayers(CardSampling(card.thinking, Knobs.of(Knob.Temperature to 0.7f)), Knobs.None)
        showModel()
        rule.onNodeWithText("Showing the values for").assertExists()
        rule.onNodeWithText("Not thinking").performClick()
        rule.onNodeWithContentDescription("Temperature, 0.7").assertExists()
    }

    @Test fun aScreenReaderHearsWhatTappingTheValueDoes() {
        showModel()
        val label = rule.onNodeWithContentDescription("Temperature, 1").fetchSemanticsNode()
        assertEquals("Type a value", label.config[SemanticsActions.OnClick].label)
    }

    @Test fun atTwiceTheFontNothingIsCut() {
        layers = layers.copy(model = Knobs.of(Knob.PresencePenalty to 1.5f))
        showModel(fontScale = 2f)
        type("Presence penalty, 1.5", "9")
        val texts =
            Knob.entries.flatMap { listOf(uiText(it.label).english, uiText(it.meaning).english) } +
                listOf("1.5", "Changed", "Reset", "Cancel", "Set", "Type a number from 0 to 2.") +
                "Reset to the model's defaults"
        for (text in texts) {
            val shown =
                rule
                    .onNode(SemanticsMatcher("shows $text") { it.shows(text) }, useUnmergedTree = true)
                    .fetchSemanticsNode()
            assertFalse("\"$text\" is cut", shown.textLayout().isCut())
        }
    }

    private fun SemanticsNode.textLayout(): TextLayoutResult {
        val results = mutableListOf<TextLayoutResult>()
        config[SemanticsActions.GetTextLayoutResult].action?.invoke(results)
        return results.single()
    }

    private fun SemanticsNode.shows(text: String) =
        SemanticsActions.GetTextLayoutResult in config &&
            config.getOrElse(SemanticsProperties.Text) { emptyList() }.any { it.text == text }

    /** Whether any of the text is missing: cut short with an ellipsis, or drawn outside its box. */
    private fun TextLayoutResult.isCut(): Boolean =
        (0 until lineCount).any { line ->
            isLineEllipsized(line) ||
                getLineRight(line) - getLineLeft(line) > size.width + 1 ||
                getLineBottom(line) > size.height + 1
        }
}

/** [text] as this knob's value, a refusal's reason in English. */
private fun Knob.typed(text: String): TypedValue = typed(text) { it.english }
