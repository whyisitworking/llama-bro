package com.suhel.llamabro.demo.ui.shell

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.github.takahirom.roborazzi.captureRoboImage
import com.suhel.llamabro.demo.data.ChatSummary
import com.suhel.llamabro.demo.designsystem.foundation.DemoTheme
import com.suhel.llamabro.demo.designsystem.foundation.LocalDemoColors
import com.suhel.llamabro.demo.designsystem.foundation.ThemeMode
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.time.ZoneOffset

/**
 * The drawer with more chats than fit, so the last ones run under its foot, while the server runs: one golden in each
 * theme in `src/test/snapshots`. The foot's glass is whole from its divider down (D245), and its Server row says
 * "Running".
 */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w360dp-h800dp-xhdpi")
class DrawerScreenshotsTest {
    @get:Rule
    val rule = createComposeRule()

    private val chats =
        (1L..24L).map { id ->
            ChatSummary(
                id,
                "Chat number $id",
                NOW - id * HOUR,
                MODEL,
                "The last words of chat $id",
                lastFromUser = false,
            )
        }

    @Test fun running() {
        var mode by mutableStateOf(ThemeMode.Light)
        rule.setContent {
            DemoTheme(mode) {
                Box(Modifier.fillMaxSize().background(LocalDemoColors.current.canvas)) {
                    DrawerContent(
                        groups = ChatListFormat.group(chats, NOW, ZoneOffset.UTC),
                        searchText = "",
                        modelCount = ModelCount.OnPhone(3),
                        currentChatId = 3,
                        now = NOW,
                        zone = ZoneOffset.UTC,
                        onSearch = {},
                        onNewChat = {},
                        onOpenChat = {},
                        onModels = {},
                        onDownloads = {},
                        onLibrary = {},
                        onServer = {},
                        onSettings = {},
                        onLongPress = {},
                        serving = true,
                    )
                }
            }
        }
        for (each in listOf(ThemeMode.Light, ThemeMode.Dark)) {
            mode = each
            rule.mainClock.advanceTimeBy(SETTLE_MILLIS)
            rule.onRoot().captureRoboImage("src/test/snapshots/Drawer-Running-${each.name.lowercase()}.png")
        }
    }

    private companion object {
        const val SETTLE_MILLIS = 1_000L
        const val HOUR = 3_600_000L
        const val NOW = 1_764_000_000_000L
        const val MODEL = "unsloth/Qwen3.5-0.8B-GGUF:Q4_K_M"
    }
}
