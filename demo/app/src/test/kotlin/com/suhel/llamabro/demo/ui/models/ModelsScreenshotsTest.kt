package com.suhel.llamabro.demo.ui.models

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.github.takahirom.roborazzi.captureRoboImage
import com.suhel.llamabro.demo.data.settings.SearchFilters
import com.suhel.llamabro.demo.designsystem.components.SheetFrame
import com.suhel.llamabro.demo.designsystem.foundation.DemoTheme
import com.suhel.llamabro.demo.designsystem.foundation.LocalDemoColors
import com.suhel.llamabro.demo.designsystem.foundation.ThemeMode
import com.suhel.llamabro.demo.designsystem.patterns.chat.ThinkLevel
import com.suhel.llamabro.demo.models.DeviceFacts
import com.suhel.llamabro.demo.text.asUiText
import com.suhel.llamabro.demo.ui.chat.AttachMenuContent
import com.suhel.llamabro.demo.ui.chat.ModelSwitcherContent
import com.suhel.llamabro.demo.ui.chat.ThinkMenuContent
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * The card's own states, the sheets and a fresh install's page, light and dark, and the card's foot at twice the font
 * size, as the Library's are (D178, D219). The card draws from its previews' states; 360 dp wide at 2x.
 */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w360dp-h1600dp-xhdpi")
class ModelsScreenshotsTest {
    @get:Rule
    val rule = createComposeRule()

    private val model = ModelsPreviewData.deepOnPhone

    private fun card(name: String) =
        CardPreviews.states
            .single { it.first == name }
            .second
            .copy(page = PageView.None)

    /** With several sizes on the phone the state line names the one the question does. */
    private val oneOfSeveral =
        card(
            "On this phone",
        ).copy(state = CardState("On this phone · Q4_K_M · 3.4 GB".asUiText()))

    /** Every size in one list, the three sizes' titles under theirs, and Download (D252). */
    @Test fun cardNotOnPhone() = capture("Card-NotOnPhone") { Card(card("Not on this phone")) }

    @Test fun cardOnPhone() = capture("Card-OnPhone") { Card(card("On this phone")) }

    @Test fun cardAnotherSize() = capture("Card-AnotherSize") { Card(card("Another size")) }

    @Test fun cardRemoving() =
        capture("Card-Removing") { Card(oneOfSeveral, RemoveQuestion.Remove(model, oneOfSeveral = true)) }

    @Test fun cardStopServing() =
        capture("Card-StopServing") { Card(card("On this phone"), RemoveQuestion.StopServing(model)) }

    @Test fun cardOnPhoneLargeFont() = capture("Card-LargeFont-OnPhone", fontScale = 2f) { Card(card("On this phone")) }

    @Test fun cardRemovingLargeFont() =
        capture("Card-LargeFont-Removing", fontScale = 2f) {
            Card(oneOfSeveral, RemoveQuestion.Remove(model, oneOfSeveral = true))
        }

    @Test fun filters() =
        capture(
            "Sheet-Filters",
        ) { Sheet { FilterSheetContent(SearchFilters(seesImages = true), {}) } }

    @Test fun switcher() =
        capture("Sheet-Switcher") {
            Sheet {
                ModelSwitcherContent(
                    listOf(model),
                    model.key,
                    DeviceFacts.Fallback,
                    onSwitch = {},
                    onUseForNewChats = {},
                    onInfo = {},
                    onGetMore = {},
                    onDone = {},
                )
            }
        }

    @Test fun think() = capture("Sheet-Think") { Sheet { ThinkMenuContent(ThinkLevel.Balanced, {}, {}) } }

    @Test fun attach() =
        capture("Sheet-Attach") {
            Sheet {
                AttachMenuContent(
                    useLibrary = true,
                    onPhoto = {},
                    onDocument = {},
                    onUseLibrary = {},
                    onDone = {},
                )
            }
        }

    @Test fun freshInstall() = freshInstall("Models-FreshInstall", "Fresh install")

    @Test fun freshInstallSearching() = freshInstall("Models-FreshInstall-Searching", "Fresh install, searching")

    /** Search with nothing typed: the field as far under the bar as the searches are under it (D250). */
    @Test fun searchingNothingTyped() = freshInstall("Models-Searches", "Search, before typing")

    private fun freshInstall(name: String, state: String) =
        capture(name) {
            val page = ModelsStates().values.single { it.name == state }.page
            Box(Modifier.height(780.dp)) {
                ModelsScreen(page, ModelsActions(), onBack = null, onSettings = {}) { entry, _, modifier ->
                    EntryRow(entry, ModelsPreviewData.well, entry.size, null, null, {}, {}, {}, modifier)
                }
            }
        }

    /** A label just under the search field, the list scrolled on beneath it: it softens there rather than cuts. */
    @Test fun scrolledUnderTheField() =
        capture(
            "Models-Scrolled",
            before = {
                rule.onNodeWithTag("model_list").performSemanticsAction(SemanticsActions.ScrollBy) { it(0f, SCROLL_PX) }
            },
        ) {
            val page = ModelsStates().values.single { it.name == "Browse" }.page
            Box(Modifier.height(480.dp)) {
                ModelsScreen(page, ModelsActions(), onBack = {}) { entry, _, modifier ->
                    EntryRow(entry, ModelsPreviewData.well, entry.size, null, null, {}, {}, {}, modifier)
                }
            }
        }

    @Composable
    private fun Card(view: CardView, removing: RemoveQuestion? = null) {
        SheetFrame(pinned = { CardFootView(view.foot, CardActions(), removing = removing) }) {
            CardBody(view, CardActions())
        }
    }

    @Composable
    private fun Sheet(content: @Composable ColumnScope.() -> Unit) = SheetFrame(content = content)

    private fun capture(
        name: String,
        fontScale: Float = 1f,
        before: () -> Unit = {},
        content: @Composable () -> Unit,
    ) {
        var mode by mutableStateOf(ThemeMode.Light)
        rule.setContent {
            key(mode) {
                val density = LocalDensity.current
                CompositionLocalProvider(LocalDensity provides Density(density.density, fontScale)) {
                    DemoTheme(mode) {
                        Box(Modifier.width(360.dp).background(LocalDemoColors.current.canvas).testTag("shot")) {
                            content()
                        }
                    }
                }
            }
        }
        for (each in listOf(ThemeMode.Light, ThemeMode.Dark)) {
            mode = each
            rule.waitForIdle()
            before()
            rule.waitForIdle()
            rule
                .onNodeWithTag("shot")
                .captureRoboImage("src/test/snapshots/$name-${each.name.lowercase()}.png")
        }
    }

    private companion object {
        /** Brings the first group's label up behind the field's foot. */
        const val SCROLL_PX = 70f
    }
}
