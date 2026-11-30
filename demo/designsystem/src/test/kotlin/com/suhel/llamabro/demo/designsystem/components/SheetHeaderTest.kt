package com.suhel.llamabro.demo.designsystem.components

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.width
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.suhel.llamabro.demo.designsystem.foundation.DemoTheme
import com.suhel.llamabro.demo.designsystem.foundation.ThemeMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** A sheet's title and the action at the end of its row. */
@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "w360dp-h640dp")
class SheetHeaderTest {
    @get:Rule
    val rule = createComposeRule()

    private fun show(title: String) {
        rule.setContent {
            DemoTheme(ThemeMode.Light) {
                Box(Modifier.width(328.dp).testTag("sheet")) {
                    SheetHeader(title) { QuietButton("Reset", {}, Modifier.testTag("action")) }
                }
            }
        }
    }

    @Test
    fun aTitleIsAtTheSameHeightWithAndWithoutAnAction() {
        rule.setContent {
            DemoTheme(ThemeMode.Light) {
                Row {
                    Box(Modifier.width(150.dp)) { SheetHeader("Think") }
                    Box(Modifier.width(200.dp)) { SheetHeader("Card") { QuietButton("Reset", {}) } }
                }
            }
        }
        val alone = rule.onNodeWithText("Think").getBoundsInRoot()
        val beside = rule.onNodeWithText("Card").getBoundsInRoot()
        assertEquals(beside.top.value, alone.top.value, 0.1f)
        assertEquals(beside.bottom.value, alone.bottom.value, 0.1f)
    }

    @Test
    fun theActionEndsTheTitlesRowAndCentresOnIt() {
        show("Search filters")
        val title = rule.onNodeWithText("Search filters").getBoundsInRoot()
        val action = rule.onNodeWithTag("action").getBoundsInRoot()
        assertEquals(
            rule
                .onNodeWithTag("sheet")
                .getBoundsInRoot()
                .right.value,
            action.right.value,
            1f,
        )
        val titleCentre = (title.top + title.bottom) / 2
        assertEquals(((action.top + action.bottom) / 2).value, titleCentre.value, 1f)
    }

    @Test
    fun aLongTitleWrapsBesideItsActionAndIsAHeading() {
        val long = "Qwen3.6 35B A3B Uncensored Native Preserved Apex"
        show(long)
        val title = rule.onNodeWithText(long).getBoundsInRoot()
        val action = rule.onNodeWithTag("action").getBoundsInRoot()
        assertTrue("it wraps", title.bottom - title.top > 48.dp)
        assertTrue("never under the action", title.right <= action.left)
        assertEquals("the action stays on the first line", 0f, action.top.value, 1f)
        rule.onNodeWithText(long).assert(SemanticsMatcher.keyIsDefined(SemanticsProperties.Heading))
    }
}
