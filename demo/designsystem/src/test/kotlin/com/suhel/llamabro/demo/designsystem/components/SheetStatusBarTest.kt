package com.suhel.llamabro.demo.designsystem.components

import androidx.compose.foundation.layout.statusBarsPadding
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.unit.dp
import androidx.core.graphics.Insets
import androidx.core.view.WindowInsetsCompat
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.suhel.llamabro.demo.designsystem.foundation.DemoTheme
import com.suhel.llamabro.demo.designsystem.foundation.ThemeMode
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** On a short window an expandable sheet opens under the status bar's edge, never behind its icons. */
@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "w360dp-h640dp-mdpi")
class SheetStatusBarTest {
    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun onAShortWindowTheSheetStopsAtTheStatusBar() {
        var open by mutableStateOf(false)
        rule.setContent {
            DemoTheme(ThemeMode.Light) {
                // the page reads the status bar, as every screen's top bar does
                Box(Modifier.fillMaxWidth().statusBarsPadding())
                if (open) {
                    DemoSheet(
                        onDismissRequest = {},
                        expandable = true,
                        pinned = { PrimaryButton("Get", {}, Modifier.fillMaxWidth()) },
                    ) {
                        Box(Modifier.fillMaxWidth().height(1_500.dp))
                    }
                }
            }
        }
        rule.waitForIdle()
        rule.runOnUiThread {
            val bars =
                WindowInsetsCompat
                    .Builder()
                    .setInsets(WindowInsetsCompat.Type.statusBars(), Insets.of(0, STATUS_BAR, 0, 0))
                    .build()
            rule.activity.window.decorView
                .dispatchApplyWindowInsets(checkNotNull(bars.toWindowInsets()))
        }
        open = true
        rule.waitForIdle()
        val top = rule.onNodeWithContentDescription("Drag handle").getBoundsInRoot().top
        assertEquals(STATUS_BAR.toFloat(), top.value, 1f)
        rule.onNodeWithText("Get").assertIsDisplayed()
    }

    private companion object {
        /**
         * In px, which this density makes dp: as tall as one around a camera. The compact height (560) and the handle
         * (48) would leave 32.
         */
        const val STATUS_BAR = 48
    }
}
