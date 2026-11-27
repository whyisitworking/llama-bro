package com.suhel.llamabro.demo.designsystem.components

import androidx.compose.foundation.layout.Column
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.height
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.suhel.llamabro.demo.designsystem.foundation.DemoSize
import com.suhel.llamabro.demo.designsystem.foundation.DemoTheme
import com.suhel.llamabro.demo.designsystem.foundation.ThemeMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** D184: a quiet button's style: Link is underlined text, Outlined and Danger are pills; all are a button tall. */
@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "w411dp-h891dp")
class QuietButtonStyleTest {
    @get:Rule
    val rule = createComposeRule()

    private fun decorationOf(text: String): TextDecoration? {
        val results = mutableListOf<TextLayoutResult>()
        rule
            .onNodeWithText(text)
            .fetchSemanticsNode()
            .config
            .getOrNull(SemanticsActions.GetTextLayoutResult)
            ?.action
            ?.invoke(results)
        return results
            .single()
            .layoutInput.style.textDecoration
    }

    @Test
    fun aLinkIsUnderlinedAndAnOutlinedOrDangerButtonIsNot() {
        rule.setContent {
            DemoTheme(ThemeMode.Light) {
                Column {
                    QuietButton("Link", {})
                    QuietButton("Outlined", {}, style = QuietButtonStyle.Outlined)
                    QuietButton("Danger", {}, style = QuietButtonStyle.Danger)
                }
            }
        }
        assertEquals(TextDecoration.Underline, decorationOf("Link"))
        assertNotEquals(TextDecoration.Underline, decorationOf("Outlined"))
        assertNotEquals(TextDecoration.Underline, decorationOf("Danger"))
    }

    @Test
    fun everyStyleIsTheButtonHeight() {
        rule.setContent {
            DemoTheme(ThemeMode.Light) {
                Column {
                    for (style in QuietButtonStyle.entries) {
                        QuietButton(style.name, {}, Modifier.testTag(style.name), style = style)
                    }
                }
            }
        }
        for (style in QuietButtonStyle.entries) {
            assertEquals(style.name, DemoSize.button, rule.onNodeWithTag(style.name).getBoundsInRoot().height)
        }
    }
}
