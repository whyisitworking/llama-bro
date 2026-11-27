package com.suhel.llamabro.demo.designsystem.components

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.suhel.llamabro.demo.designsystem.foundation.DemoTheme
import com.suhel.llamabro.demo.designsystem.foundation.ThemeMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** D183: a choice among words is a card of radio rows; each row is a radio button, a whole target. */
@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "w411dp-h891dp")
class ChoiceListTest {
    @get:Rule
    val rule = createComposeRule()

    private val choices =
        listOf(
            Choice(0, "Off", "Answers straight away"),
            Choice(1, "Quick", "A short think first"),
            Choice(2, "Longer", "Not on this phone", enabled = false),
        )

    private fun show(fontScale: Float = 1f, content: @Composable () -> Unit) {
        rule.setContent {
            val density = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(density.density, fontScale)) {
                DemoTheme(ThemeMode.Light, content)
            }
        }
    }

    @Test
    fun everyRowIsARadioButtonAndOnlyTheChosenOneIsSelected() {
        show { ChoiceList(choices, selected = 1, onSelect = {}) }
        rule.onAllNodes(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.RadioButton)).assertCountEquals(3)
        rule.onNodeWithText("Quick").assertIsSelected()
        rule.onNodeWithText("Off").assertIsNotSelected()
    }

    @Test
    fun aClickCallsOnSelectWithTheRowsValueAndTheChoiceMoves() {
        var chosen by mutableIntStateOf(0)
        show { ChoiceList(choices, selected = chosen, onSelect = { chosen = it }) }
        rule.onNodeWithText("Quick").performClick()
        rule.waitForIdle()
        assertEquals(1, chosen)
        rule.onNodeWithText("Quick").assertIsSelected()
        rule.onNodeWithText("Off").assertIsNotSelected()
    }

    @Test
    fun aDisabledRowDoesNothingAndItsSubtitleIsStillRead() {
        var picked = -1
        show { ChoiceList(choices, selected = 0, onSelect = { picked = it }) }
        rule.onNodeWithText("Longer").assertIsNotEnabled()
        rule.onNodeWithText("Not on this phone").assertExists()
        rule.onNodeWithText("Off").assertIsEnabled()
        rule.onNodeWithText("Longer").performClick()
        rule.waitForIdle()
        assertEquals(-1, picked)
    }

    @Test
    fun anOptionalChoiceWithNothingChosenSelectsNoRow() {
        show { ChoiceList(choices, selected = null, onSelect = {}) }
        for (title in listOf("Off", "Quick", "Longer")) rule.onNodeWithText(title).assertIsNotSelected()
    }

    @Test
    fun atLargeFontTheTitleWrapsAndTheRowStaysSelected() {
        val title = "A title long enough to need a second line at twice the font size"
        show(fontScale = 2f) {
            ChoiceList(listOf(Choice("a", title, "Why"), Choice("b", "Other")), selected = "a", onSelect = {})
        }
        val results = mutableListOf<TextLayoutResult>()
        rule
            .onNodeWithText(title)
            .fetchSemanticsNode()
            .config
            .getOrNull(SemanticsActions.GetTextLayoutResult)
            ?.action
            ?.invoke(results)
        assertTrue("the title wraps", results.single().lineCount > 1)
        rule.onNodeWithText(title).assertIsSelected()
    }

    @Test
    fun aChoiceRowAloneIsOneRadioButtonThatCallsItsClick() {
        var clicked = 0
        show { ChoiceRow("Basic", selected = true, onClick = { clicked++ }, subtitle = "Three sizes") }
        rule.onNodeWithText("Basic").assertIsSelected()
        rule.onNodeWithText("Basic").performClick()
        assertEquals(1, clicked)
    }

    @Test
    fun theGroupSaysHowManyRowsItHasForTalkBack() {
        show { ChoiceList(choices, selected = 1, onSelect = {}) }
        val info =
            rule
                .onNode(SemanticsMatcher.keyIsDefined(SemanticsProperties.CollectionInfo))
                .fetchSemanticsNode()
                .config[SemanticsProperties.CollectionInfo]
        assertEquals(3, info.rowCount)
        assertEquals(1, info.columnCount)
    }
}
