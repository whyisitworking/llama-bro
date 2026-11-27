package com.suhel.llamabro.demo.designsystem.components

import androidx.compose.ui.test.assertLeftPositionInRootIsEqualTo
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.suhel.llamabro.demo.designsystem.foundation.DemoSpacing
import com.suhel.llamabro.demo.designsystem.foundation.DemoTheme
import com.suhel.llamabro.demo.designsystem.foundation.ThemeMode
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** D185: the top bar with Back, and a page title on the gutter when there is no Back. */
@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "w411dp-h891dp")
class TopBarTest {
    @get:Rule
    val rule = createComposeRule()

    @Test
    fun withOnBackABackNodeCallsIt() {
        var backs = 0
        rule.setContent { DemoTheme(ThemeMode.Light) { TopBar("Settings", onBack = { backs++ }) } }
        rule.onNodeWithText("Settings").assertExists()
        rule.onNodeWithContentDescription("Back").performClick()
        assertEquals(1, backs)
    }

    @Test
    fun withoutOnBackThereIsNoBackAndTheTitleStartsOnTheGutter() {
        rule.setContent { DemoTheme(ThemeMode.Light) { TopBar("Server", onBack = null) } }
        rule.onNodeWithContentDescription("Back").assertDoesNotExist()
        rule.onNodeWithText("Server").assertLeftPositionInRootIsEqualTo(DemoSpacing.gutter)
    }
}
