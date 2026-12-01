package com.suhel.llamabro.demo.designsystem.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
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
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.github.takahirom.roborazzi.RoborazziOptions
import com.github.takahirom.roborazzi.RoborazziTaskType
import com.github.takahirom.roborazzi.captureRoboImage
import com.suhel.llamabro.demo.designsystem.foundation.DemoTheme
import com.suhel.llamabro.demo.designsystem.foundation.ThemeMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import javax.imageio.ImageIO

/** D183: a choice among words is a card of radio rows; each row is a radio button, a whole target. */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w411dp-h891dp")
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
    fun aChosenRowThatIsDisabledIsDrawnAsStronglyAsAnEnabledOneAndOtherDisabledRowsAreNot() {
        show {
            Column(Modifier.background(Color.White)) {
                for ((tag, selected, enabled) in listOf(
                    Triple("here", true, true),
                    Triple("gone", true, false),
                    Triple("lacking", false, false),
                )) {
                    ChoiceRow("NPU", selected, {}, Modifier.testTag(tag), "Not on this phone", enabled)
                }
            }
        }
        val here = darkest("here")
        assertEquals(here, darkest("gone"))
        assertTrue("other disabled rows stay faint", darkest("lacking") > here + FAINTER)
        rule.onNodeWithTag("gone").assertIsSelected().assertIsNotEnabled()
    }

    /** How dark the darkest pixel of the row's words is, 0 (black) to 255. */
    private fun darkest(tag: String): Int {
        val file = File("build/measure/choice-$tag.png")
        rule.onNodeWithTag(tag).captureRoboImage(file.path, RoborazziOptions(taskType = RoborazziTaskType.Record))
        val image = ImageIO.read(file)
        // past the radio mark
        val words = image.width / 5 until image.width
        return (0 until image.height).minOf { y -> words.minOf { x -> (image.getRGB(x, y) shr 8) and 0xff } }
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

    private companion object {
        const val FAINTER = 60
    }
}
