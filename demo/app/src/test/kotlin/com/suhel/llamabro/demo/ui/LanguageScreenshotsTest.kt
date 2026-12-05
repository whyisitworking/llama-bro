package com.suhel.llamabro.demo.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.github.takahirom.roborazzi.captureRoboImage
import com.suhel.llamabro.demo.designsystem.components.SheetFrame
import com.suhel.llamabro.demo.designsystem.foundation.DemoTheme
import com.suhel.llamabro.demo.designsystem.foundation.LocalDemoColors
import com.suhel.llamabro.demo.designsystem.foundation.ThemeMode
import com.suhel.llamabro.demo.ui.chat.ChatPreviewScreen
import com.suhel.llamabro.demo.ui.chat.ChatScreenStates
import com.suhel.llamabro.demo.ui.chat.ReportContent
import com.suhel.llamabro.demo.ui.chat.ReportPictures
import com.suhel.llamabro.demo.ui.library.LibraryActions
import com.suhel.llamabro.demo.ui.library.LibraryContent
import com.suhel.llamabro.demo.ui.library.libraryStates
import com.suhel.llamabro.demo.ui.models.EntryRow
import com.suhel.llamabro.demo.ui.models.ModelsActions
import com.suhel.llamabro.demo.ui.models.ModelsPage
import com.suhel.llamabro.demo.ui.models.ModelsPreviewData
import com.suhel.llamabro.demo.ui.models.ModelsScreen
import com.suhel.llamabro.demo.ui.models.ModelsStates
import com.suhel.llamabro.demo.ui.settings.HomeStates
import com.suhel.llamabro.demo.ui.settings.PreviewRoutes
import com.suhel.llamabro.demo.ui.settings.SettingsHome
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * The main screens, and a reply's Report row and step (D265), in two of the languages the demo speaks (D264), light and
 * dark: German, the longest of them, and Japanese, the one CJK script with its own line breaking, so text that grows
 * or wraps differently can't move a layout unseen (D228). Goldens in `src/test/snapshots/lang/<language>/`, drawn from
 * the same preview states as the English goldens.
 */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w360dp-h800dp-xhdpi")
class LanguageScreenshotsTest {
    @get:Rule
    val rule = createComposeRule()

    @Test fun german() = everyScreen("de")

    @Test fun japanese() = everyScreen("ja")

    private fun everyScreen(language: String) {
        RuntimeEnvironment.setQualifiers("+$language")
        val screens = screens()
        var mode by mutableStateOf(ThemeMode.Light)
        var screen by mutableStateOf(screens.first())
        rule.setContent {
            key(mode, screen) {
                DemoTheme(mode) {
                    Box(Modifier.width(360.dp).height(screen.height).background(LocalDemoColors.current.canvas)) {
                        screen.content()
                    }
                }
            }
        }
        for (each in listOf(ThemeMode.Light, ThemeMode.Dark)) {
            for (one in screens) {
                mode = each
                screen = one
                rule.waitForIdle()
                rule
                    .onRoot()
                    .captureRoboImage("src/test/snapshots/lang/$language/${one.name}-${each.name.lowercase()}.png")
            }
        }
    }

    private class Screen(val name: String, val height: Dp = 780.dp, val content: @Composable () -> Unit)

    private fun screens(): List<Screen> {
        val chat = ChatScreenStates().values.single { it.name == "Stored chat, downloading" }
        val noPicker = ChatScreenStates().values.single { it.name == "No photo picker" }
        val fresh = ModelsStates().values.single { it.name == "Fresh install" }.page
        val browse = ModelsStates().values.single { it.name == "Browse" }.page
        val home = HomeStates().values.last().state
        return listOf(
            Screen("Chat-Downloading") { ChatPreviewScreen(chat) },
            Screen("Chat-NoPhotoPicker") { ChatPreviewScreen(noPicker) },
            Screen("Models-FreshInstall") { Models(fresh, back = false) },
            Screen("Models-Browse", 1200.dp) { Models(browse, back = true) },
            Screen("Settings-Home", 900.dp) {
                SettingsHome(home, onBack = {}, onOpen = {}, routes = PreviewRoutes)
            },
        ) +
            ReportPictures().values.map { picture ->
                Screen("ChatReport-${picture.name}", 420.dp) { SheetFrame { ReportContent(picture) } }
            } +
            listOf("ReadyEmpty", "Importing", "FailedImport", "AnotherEmbedderBuiltIt").map { name ->
                val state = libraryStates.first { it.name == name }
                Screen("Library-$name", 1000.dp) {
                    Box(Modifier.fillMaxSize()) {
                        LibraryContent(
                            state.page,
                            LibraryActions(onBack = {}),
                            asking = state.asking,
                            query = state.query,
                        )
                    }
                }
            }
    }

    @Composable
    private fun Models(page: ModelsPage, back: Boolean) {
        ModelsScreen(page, ModelsActions(), onBack = if (back) ({}) else null, onSettings = {}) { entry, _, modifier ->
            EntryRow(entry, ModelsPreviewData.well, entry.size, null, null, {}, {}, {}, modifier)
        }
    }
}
