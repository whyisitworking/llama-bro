package com.suhel.llamabro.demo.ui.chat

import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.suhel.llamabro.demo.data.AppLayout
import com.suhel.llamabro.demo.designsystem.foundation.DemoTheme
import com.suhel.llamabro.demo.designsystem.foundation.ThemeMode
import com.suhel.llamabro.demo.runtime.DocumentLimits
import com.suhel.llamabro.demo.text.asUiText
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** The lines above the message bar answer what the person just did, so a screen reader reads each as it appears. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35], qualifiers = "w360dp-h800dp")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class LiveLinesTest {
    @get:Rule val rule = createComposeRule()

    private val polite = SemanticsMatcher.expectValue(SemanticsProperties.LiveRegion, LiveRegionMode.Polite)

    @Test fun theLimitLineAndTheProblemLineAreReadOutAsTheyAppear() {
        val problem = ProblemLine().apply { show("That photo couldn't be opened.".asUiText()) }
        val bar = ChatBar(ChatPreviewData.header("Qwen3.5 0.8B"), "", waking = false)
        val bottom = ChatBottom(false, problem.shown.value, DocumentLimits.notSearched())
        rule.setContent {
            DemoTheme(ThemeMode.Light) {
                ChatContent(
                    ChatScreenState(bar, emptyList(), false, bottom),
                    ChatLive({ null }, { ComposerDraft() }, { ChatPreviewData.composerIdle }, { null }),
                    ChatScreenActions(),
                    AppLayout.Sidebar,
                    MessageStyle.Open,
                )
            }
        }
        rule.onNodeWithTag("limit_line").assert(polite)
        rule.onNodeWithTag("problem_line").assert(polite)
    }
}
