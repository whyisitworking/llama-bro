package com.suhel.llamabro.demo.ui.chat

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.github.takahirom.roborazzi.captureRoboImage
import com.suhel.llamabro.demo.designsystem.components.SheetFrame
import com.suhel.llamabro.demo.designsystem.foundation.DemoTheme
import com.suhel.llamabro.demo.designsystem.foundation.LocalDemoColors
import com.suhel.llamabro.demo.designsystem.foundation.ThemeMode
import com.suhel.llamabro.demo.ui.shell.ActionsContent
import com.suhel.llamabro.demo.ui.shell.ChatActionsStates
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** The line when dictation can't start (D235). */
private const val DICTATION_FAILED = "Dictation not started"

/**
 * The chat's top bar and the line above its message bar, a chat's actions (D224) and a reply's Report row and step
 * (D265): goldens in `src/test/snapshots`,
 * light and dark, as the Library page's, with the fullest bars and the question at twice the font size too.
 */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w360dp-h800dp-xhdpi")
class ChatScreenshotsTest {
    @get:Rule
    val rule = createComposeRule()

    private val chats =
        ChatScreenStates()
            .values
            .filter { it.name in setOf(DOWNLOADING, "$DOWNLOADING, bubbles", "No photo picker", DICTATION_FAILED) }
            .toList()

    private val downloads = chats.filter { it.name.startsWith(DOWNLOADING) }

    @Test fun chat() = capture("Chat", chats, { it.name }) { ChatPreviewScreen(it) }

    @Test fun chatAtLargeFont() =
        capture(
            "Chat-LargeFont",
            downloads,
            { it.name },
            fontScale = 2f,
        ) { ChatPreviewScreen(it) }

    @Test fun actions() =
        capture("ChatActions", ChatActionsStates().values.toList(), { it.name }) {
            SheetFrame { ActionsContent(it.title, it.asking, onRename = {}, onAskDelete = {}, onDelete = {}) }
        }

    @Test fun report() =
        capture("ChatReport", ReportPictures().values.toList(), { it.name }) { SheetFrame { ReportContent(it) } }

    @Test fun questionAtLargeFont() =
        capture(
            "ChatActions-LargeFont",
            ChatActionsStates().values.filter { it.name == "AskingToDelete" }.toList(),
            { it.name },
            fontScale = 2f,
        ) { SheetFrame { ActionsContent(it.title, it.asking, onRename = {}, onAskDelete = {}, onDelete = {}) } }

    private fun <T> capture(
        name: String,
        states: List<T>,
        stateName: (T) -> String,
        fontScale: Float = 1f,
        content: @Composable (T) -> Unit,
    ) {
        var mode by mutableStateOf(ThemeMode.Light)
        var state by mutableStateOf(states.first())
        rule.setContent {
            key(mode, state) {
                val density = LocalDensity.current
                CompositionLocalProvider(LocalDensity provides Density(density.density, fontScale)) {
                    DemoTheme(mode) {
                        Box(Modifier.width(360.dp).background(LocalDemoColors.current.canvas)) { content(state) }
                    }
                }
            }
        }
        for (each in listOf(ThemeMode.Light, ThemeMode.Dark)) {
            for (one in states) {
                mode = each
                state = one
                rule.waitForIdle()
                val file = stateName(one).split(", ", " ").joinToString("") { it.replaceFirstChar(Char::uppercase) }
                rule.onRoot().captureRoboImage("src/test/snapshots/$name-$file-${each.name.lowercase()}.png")
            }
        }
    }

    private companion object {
        const val DOWNLOADING = "Stored chat, downloading"
    }
}
