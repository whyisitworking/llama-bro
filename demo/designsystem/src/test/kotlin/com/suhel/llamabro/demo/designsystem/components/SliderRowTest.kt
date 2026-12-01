package com.suhel.llamabro.demo.designsystem.components

import android.graphics.Rect
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.ViewRootForTest
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.height
import androidx.compose.ui.unit.width
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.suhel.llamabro.demo.designsystem.foundation.DemoSize
import com.suhel.llamabro.demo.designsystem.foundation.DemoSpacing
import com.suhel.llamabro.demo.designsystem.foundation.DemoTheme
import com.suhel.llamabro.demo.designsystem.foundation.ThemeMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** A slider's value typed instead of dragged, and its Reset (D223). */
@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "w411dp-h891dp")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class SliderRowTest {
    @get:Rule
    val rule = createComposeRule()

    private val slider = SemanticsMatcher.keyIsDefined(SemanticsProperties.ProgressBarRangeInfo)
    private var value by mutableStateOf(1f)
    private var resets = 0

    private val entry =
        ValueEntry(
            "0 to 2",
            { text -> text.toFloatOrNull()?.let(TypedValue::Number) ?: TypedValue.Refused("Type a number.") },
        ) { value = it }

    private fun show(entry: ValueEntry? = this.entry, fontScale: Float = 1f, detail: String = DETAIL) =
        rule.setContent {
            val density = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(density.density, fontScale)) {
                DemoTheme(ThemeMode.Light) {
                    Column(Modifier.width(294.dp)) {
                        SliderRow(
                            "Heat",
                            value,
                            { it.toString() },
                            0f..2f,
                            steps = 3,
                            onValueChange = { value = it },
                            detail = detail,
                            note = "Changed",
                            onReset = { resets++ },
                            entry = entry,
                        )
                    }
                }
            }
        }

    @Test
    fun theTypedValueIsSetBetweenTheStopsAndTheFieldCloses() {
        show()
        rule.onNodeWithContentDescription("Heat, 1.0").performClick()
        rule.onNode(hasSetTextAction()).assertIsFocused().performTextInput("0.93")
        rule.onNodeWithText("Set").performClick()
        assertEquals(0.93f, value)
        rule.onNodeWithContentDescription("Heat, 0.93").assertExists()
        rule.onAllNodesWithText("Set").assertCountEquals(0)
        // the slider says the value itself, not the stop its thumb is nearest
        rule
            .onNodeWithContentDescription("Heat")
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "0.93"))
    }

    @Test
    fun refusedTextSetsNothingAndItsReasonIsAnnounced() {
        show()
        rule.onNodeWithContentDescription("Heat, 1.0").performClick()
        rule.onNodeWithText("Set").assertIsNotEnabled()
        rule.onNode(hasSetTextAction()).performTextInput("x")
        rule
            .onNodeWithText("Type a number.")
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.LiveRegion, LiveRegionMode.Polite))
        rule.onNodeWithText("Set").assertIsNotEnabled().performClick()
        rule.onNodeWithText("Cancel").performClick()
        assertEquals(1f, value)
        rule.onNodeWithContentDescription("Heat, 1.0").assertExists()
    }

    @Test
    fun theValueAndResetAreWholeTargetsNamedForTheirRow() {
        show()
        for (name in listOf("Heat, 1.0", "Reset Heat")) {
            assertTrue(name, rule.onNodeWithContentDescription(name).getBoundsInRoot().height >= DemoSize.target)
        }
        rule.onNodeWithContentDescription("Reset Heat").performClick()
        assertEquals(1, resets)
    }

    @Test
    fun theSliderIsHiddenWhileTheValueIsTyped() {
        show()
        rule.onNode(slider).assertExists()
        rule.onNodeWithContentDescription("Heat, 1.0").performClick()
        rule.onNode(slider).assertDoesNotExist()
        rule.onNode(hasSetTextAction()).performTextInput("x")
        rule.onNode(slider).assertDoesNotExist()
        rule.onNodeWithText("Cancel").performClick()
        rule.onNode(slider).assertExists()
        rule.onNodeWithContentDescription("Heat, 1.0").performClick()
        rule.onNode(hasSetTextAction()).performTextInput("0.93")
        rule.onNodeWithText("Set").performClick()
        rule.onNode(slider).assertExists()
    }

    @Test
    fun aDragTheFieldTookOverIsForgotten() {
        show()
        rule.onNode(slider).performTouchInput {
            down(center)
            moveTo(centerRight)
        }
        rule.onNodeWithContentDescription("Heat, 2.0").performSemanticsAction(SemanticsActions.OnClick)
        rule.onNodeWithText("Cancel").performSemanticsAction(SemanticsActions.OnClick)
        assertEquals(1f, value)
        rule.onNodeWithContentDescription("Heat, 1.0").assertExists()
    }

    @Test
    fun theWordsAreCloseAndEveryTargetIsWholeAndApartFromTheSlider() {
        show()
        val title = rule.onNodeWithText("Heat").getBoundsInRoot()
        val detail = rule.onNodeWithText(DETAIL).getBoundsInRoot()
        assertTrue("the words are close", detail.top - title.bottom in DemoSpacing.inline..DemoSpacing.block)
        val track = rule.onNode(slider).getBoundsInRoot()
        for (name in listOf("Heat, 1.0", "Reset Heat")) {
            val target = rule.onNodeWithContentDescription(name).getBoundsInRoot()
            assertTrue(name, target.height >= DemoSize.target && target.width >= DemoSize.target)
            assertTrue("$name is over the slider", target.bottom <= track.top)
        }
    }

    /** A node's accessibility bounds leave out what another node covers (F193), which its layout bounds don't show. */
    @Test
    fun theTargetsAreWholeForAScreenReaderUnderAWideText() {
        show(detail = WIDE_DETAIL)
        for (name in listOf("Heat, 1.0", "Reset Heat")) {
            val node = rule.onNodeWithContentDescription(name).fetchSemanticsNode()
            val view = (node.root as ViewRootForTest).view
            val bounds = Rect()
            rule.runOnIdle {
                checkNotNull(view.accessibilityNodeProvider.createAccessibilityNodeInfo(node.id))
                    .getBoundsInScreen(bounds)
            }
            val least = with(rule.density) { DemoSize.target.roundToPx() }
            assertTrue("$name is ${bounds.height()} px high, not $least", bounds.height() >= least)
        }
    }

    @Test
    fun withoutAnEntryTheValueIsOnlyText() {
        show(entry = null)
        rule.onAllNodes(hasText("1.0") and hasClickAction()).assertCountEquals(0)
    }

    @Test
    fun atTwiceTheFontTheButtonsMoveUnderTheField() {
        show(fontScale = 2f)
        rule.onNodeWithContentDescription("Heat, 1.0").performClick()
        val field = rule.onNode(hasSetTextAction()).getBoundsInRoot()
        assertTrue(rule.onNodeWithText("Set").getBoundsInRoot().top >= field.bottom)
        assertTrue(rule.onNodeWithText("Cancel").getBoundsInRoot().top >= field.bottom)
    }

    private companion object {
        const val DETAIL = "Higher is hotter"
        const val WIDE_DETAIL = "Higher is hotter, and this text is long enough to reach under the value and wrap"
    }
}
