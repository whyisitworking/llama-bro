package com.suhel.llamabro.demo.ui.library

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeUp
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.suhel.llamabro.demo.designsystem.foundation.DemoTheme
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Where the Library page's content ends: in every state, its last line scrolls clear of the bar that floats over it. */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w360dp-h640dp-xhdpi")
class LibraryPageLayoutTest {
    @get:Rule
    val rule = createComposeRule()

    @Test fun everyStatesLastLineScrollsClearOfTheBar() {
        var state by mutableStateOf(libraryStates.first())
        rule.setContent {
            DemoTheme {
                Box(Modifier.width(360.dp).height(640.dp)) {
                    LibraryContent(state.page, LibraryActions(), asking = state.asking, query = state.query)
                }
            }
        }
        for (each in libraryStates) {
            state = each
            rule.waitForIdle()
            repeat(SWIPES) { rule.onNodeWithTag("library_page").performTouchInput { swipeUp() } }
            rule.waitForIdle()
            val bars = rule.onAllBars()
            if (bars.isEmpty()) continue
            val barTop = bars.first().top
            val lowest =
                rule
                    .onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsProperties.Text), useUnmergedTree = true)
                    .fetchSemanticsNodes()
                    .map { it.boundsInRoot }
                    .filter { it.top < barTop }
                    .maxOf { it.bottom }
            assertTrue("${each.name}: the last line ends at $lowest, under the bar at $barTop", lowest <= barTop + 0.5f)
        }
    }

    // the bar's top, when the page has one: the results of a search take it away
    private fun androidx.compose.ui.test.junit4.ComposeContentTestRule.onAllBars() =
        onAllNodes(
            androidx.compose.ui.test
                .hasTestTag("library_bar"),
        ).fetchSemanticsNodes()
            .map { it.boundsInRoot }

    private companion object {
        const val SWIPES = 4
    }
}
