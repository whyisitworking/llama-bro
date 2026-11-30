package com.suhel.llamabro.demo.ui.models

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.suhel.llamabro.demo.data.settings.SearchFilters
import com.suhel.llamabro.demo.designsystem.foundation.DemoTheme
import com.suhel.llamabro.demo.designsystem.foundation.ThemeMode
import org.junit.Assert.assertFalse
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** What the filter for pictures leaves out is said in full on a 360 dp phone, at the usual font and at twice it. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35], qualifiers = "w360dp-h1600dp")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class FilterSheetTextTest {
    @get:Rule val rule = createComposeRule()

    @Test fun theSwitchsCaveatIsNeverCut() {
        var fontScale by mutableFloatStateOf(1f)
        rule.setContent {
            CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, fontScale)) {
                DemoTheme(ThemeMode.Light) {
                    Column(Modifier.width(328.dp)) { FilterSheetContent(SearchFilters()) {} }
                }
            }
        }
        for (scale in listOf(1f, 2f)) {
            fontScale = scale
            rule.waitForIdle()
            val results = mutableListOf<TextLayoutResult>()
            rule
                .onNodeWithText("Only models tagged as taking pictures.", substring = true, useUnmergedTree = true)
                .fetchSemanticsNode()
                .config[SemanticsActions.GetTextLayoutResult]
                .action
                ?.invoke(results)
            val layout = results.single()
            assertFalse("at ${scale}x", (0 until layout.lineCount).any(layout::isLineEllipsized))
        }
    }
}
