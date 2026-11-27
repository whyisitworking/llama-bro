package com.suhel.llamabro.demo.designsystem.components

import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.suhel.llamabro.demo.designsystem.foundation.DemoTheme
import com.suhel.llamabro.demo.designsystem.foundation.ThemeMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** D183: two to four short peers, each a radio button, the chosen one selected. */
@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "w411dp-h891dp")
class SegmentedButtonTest {
    @get:Rule
    val rule = createComposeRule()

    @Test
    fun everySegmentIsARadioButtonAndOnlyTheChosenOneIsSelected() {
        var picked = -1
        rule.setContent {
            DemoTheme(ThemeMode.Light) { SegmentedButton(listOf("Basic", "Advanced"), 0, { picked = it }) }
        }
        rule.onAllNodes(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.RadioButton)).assertCountEquals(2)
        rule.onNodeWithText("Basic").assertIsSelected()
        rule.onNodeWithText("Advanced").assertIsNotSelected()
        rule.onNodeWithText("Advanced").performClick()
        assertEquals(1, picked)
    }

    @Test
    fun oneSegmentIsRefused() = assertRefused(1)

    @Test
    fun fiveSegmentsAreRefused() = assertRefused(5)

    private fun assertRefused(count: Int) {
        val failure =
            runCatching {
                rule.setContent { DemoTheme(ThemeMode.Light) { SegmentedButton(List(count) { "Option $it" }, 0, {}) } }
            }.exceptionOrNull()
        // composition may wrap the refusal, but it is the require that fails
        assertNotNull(
            "$count segments",
            generateSequence(failure) { it.cause }.firstOrNull { it is IllegalArgumentException },
        )
    }
}
