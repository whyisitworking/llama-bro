package com.suhel.llamabro.demo.designsystem.components

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.suhel.llamabro.demo.designsystem.foundation.DemoTheme
import com.suhel.llamabro.demo.designsystem.foundation.ThemeMode
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** A plain sheet taller than the window scrolls, so its last action can be reached. */
@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "w360dp-h640dp-mdpi")
class TallSheetTest {
    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun theLastActionOfATallSheetCanBeReached() {
        var taps = 0
        rule.setContent {
            DemoTheme(ThemeMode.Light) {
                DemoSheet(onDismissRequest = {}) {
                    Box(Modifier.fillMaxWidth().height(1_000.dp))
                    QuietButton("Use the model's values", { taps++ })
                }
            }
        }
        val action = rule.onNodeWithText("Use the model's values")
        action.assertIsNotDisplayed()
        action.performScrollTo()
        action.assertIsDisplayed()
        action.performClick()
        assertEquals(1, taps)
    }

    @Test
    fun itsPinnedActionStaysInView() {
        rule.setContent {
            DemoTheme(ThemeMode.Light) {
                DemoSheet(onDismissRequest = {}, pinned = { PrimaryButton("Get", {}, Modifier.fillMaxWidth()) }) {
                    Box(Modifier.fillMaxWidth().height(1_000.dp))
                }
            }
        }
        rule.onNodeWithText("Get").assertIsDisplayed()
    }
}
