package com.suhel.llamabro.demo.designsystem.patterns.models

import androidx.compose.foundation.layout.Column
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertHeightIsEqualTo
import androidx.compose.ui.test.assertWidthIsEqualTo
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.suhel.llamabro.demo.designsystem.components.DemoIcons
import com.suhel.llamabro.demo.designsystem.foundation.DemoTheme
import com.suhel.llamabro.demo.designsystem.foundation.ThemeMode
import com.suhel.llamabro.devicetest.StrictGuardRule
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** The model row's pieces: the fit symbol, the capability line and the loading slot. */
@RunWith(AndroidJUnit4::class)
class ModelRowBehaviourTest {
    @get:Rule(order = Int.MIN_VALUE)
    val strict = StrictGuardRule()

    @get:Rule
    val rule = createComposeRule()

    @Test
    fun fitSymbolsShareOneSize() {
        rule.setContent {
            DemoTheme(ThemeMode.Light) {
                Column {
                    for (level in FitLevel.entries) FitSymbol(level, "words $level", Modifier.testTag("fit_$level"))
                }
            }
        }
        for (level in FitLevel.entries) {
            rule.onNodeWithTag("fit_$level").assertWidthIsEqualTo(20.dp).assertHeightIsEqualTo(20.dp)
        }
    }

    @Test
    fun fitSymbolSpeaksItsWords() {
        rule.setContent { DemoTheme(ThemeMode.Light) { FitSymbol(FitLevel.TooBig, "Too big") } }
        rule.onNodeWithContentDescription("Too big").assertExists()
    }

    @Test
    fun aLongPressOnTheFitSymbolShowsNothing() {
        rule.setContent { DemoTheme(ThemeMode.Light) { FitSymbol(FitLevel.Well, "Runs well") } }
        // the words are a description, not text, and no tooltip shows them (design-system.md, rule 31)
        rule.onNodeWithContentDescription("Runs well").performTouchInput { longClick() }
        rule.mainClock.advanceTimeBy(TOOLTIP_WOULD_SHOW)
        rule.onNodeWithText("Runs well").assertDoesNotExist()
    }

    @Test
    fun capabilityIconsReadCapabilitiesThenTheFact() {
        rule.setContent {
            DemoTheme(ThemeMode.Light) {
                CapabilityIcons(
                    listOf(DemoIcons.CapabilityThinks to "Thinks", DemoIcons.CapabilityImages to "Sees images"),
                    "1.2M downloads",
                )
            }
        }
        rule.onNodeWithContentDescription("Thinks, Sees images, 1.2M downloads", useUnmergedTree = true).assertExists()
    }

    private companion object {
        /** Longer than Material's long-press tooltip takes to appear. */
        const val TOOLTIP_WOULD_SHOW = 2_000L
    }
}
