package com.suhel.llamabro.demo.designsystem.components

import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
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

/** A title that opens something fills the bar between its actions, whatever its name's length (D187, N2). */
@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "w411dp-h891dp")
class TopBarTitleTest {
    @get:Rule
    val rule = createComposeRule()

    @Test
    fun aTappableTitleFillsTheBarBetweenItsActions() {
        rule.setContent {
            DemoTheme(ThemeMode.Light) {
                TopBar(
                    title = { TopBarTitle("Qwen", onClick = {}, modifier = Modifier.testTag("title")) },
                    start = { IconAction(DemoIcons.Menu, "Chats", onClick = {}) },
                    end = { IconAction(DemoIcons.NewChat, "New chat", onClick = {}) },
                )
            }
        }
        val bar = 411f
        val expected = bar - 2 * DemoSpacing.gutter.value - 2 * DemoSize.target.value - 2 * DemoSpacing.compact.value
        assertEquals(
            expected,
            rule
                .onNodeWithTag("title")
                .getBoundsInRoot()
                .width.value,
            1f,
        )
    }

    @Test
    fun aPlainPageTitleIsJustItsText() {
        rule.setContent {
            DemoTheme(ThemeMode.Light) {
                TopBar(title = { TopBarTitle("Models", modifier = Modifier.testTag("title")) })
            }
        }
        assertTrue(
            rule
                .onNodeWithTag("title")
                .getBoundsInRoot()
                .width.value < 200f,
        )
    }
}
