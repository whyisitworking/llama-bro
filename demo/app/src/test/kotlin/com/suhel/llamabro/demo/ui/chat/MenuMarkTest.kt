package com.suhel.llamabro.demo.ui.chat

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.suhel.llamabro.demo.data.AppLayout
import com.suhel.llamabro.demo.designsystem.foundation.DemoTheme
import com.suhel.llamabro.demo.designsystem.foundation.ThemeMode
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** The chat's menu has a dot while the server runs, read out with the menu (D247), and none once it stops. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35], qualifiers = "w360dp-h800dp")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class MenuMarkTest {
    @get:Rule val rule = createComposeRule()

    @Test fun theMenuSaysTheServerRunsWhileItDoes() {
        var serving by mutableStateOf(true)
        val bar = ChatBar(ChatPreviewData.header("Qwen3.5 0.8B"), "", waking = false)
        rule.setContent {
            DemoTheme(ThemeMode.Light) {
                ChatContent(
                    ChatScreenState(bar, emptyList(), false, ChatBottom(false, null, null)),
                    ChatLive({ null }, { ComposerDraft() }, { ChatPreviewData.composerIdle }, { null }),
                    ChatScreenActions(),
                    AppLayout.Sidebar,
                    MessageStyle.Open,
                    serving = serving,
                )
            }
        }
        val menu = rule.onNodeWithContentDescription("Chats")
        menu.assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "Server running"))
        rule.runOnIdle { serving = false }
        menu.assert(SemanticsMatcher.keyNotDefined(SemanticsProperties.StateDescription))
    }
}
