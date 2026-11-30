package com.suhel.llamabro.demo.ui.chat

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasContentDescriptionExactly
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpRect
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.height
import androidx.compose.ui.unit.width
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.suhel.llamabro.demo.data.AppLayout
import com.suhel.llamabro.demo.designsystem.foundation.DemoSize
import com.suhel.llamabro.demo.designsystem.foundation.DemoSpacing
import com.suhel.llamabro.demo.designsystem.foundation.DemoTheme
import com.suhel.llamabro.demo.designsystem.foundation.ThemeMode
import com.suhel.llamabro.demo.models.Catalog
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * The chat's top bar on a 360 dp phone (D224): the menu only a stored chat has, and the title's pill with the model's
 * name whole and the download's ring inside it, in both layouts, at the usual font size and at twice it.
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35], qualifiers = "w800dp-h800dp")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ChatTopBarTest {
    @get:Rule val rule = createComposeRule()

    private data class Shown(val layout: AppLayout, val bar: ChatBar, val fontScale: Float, val width: Dp = WIDTH)

    private fun bar(
        layout: AppLayout,
        title: String,
        model: String = "Qwen3.5 0.8B",
        downloading: Boolean = false,
        fontScale: Float = 1f,
    ): Shown {
        val header =
            if (downloading) ChatPreviewData.header(model, 0.41f, ARRIVING) else ChatPreviewData.header(model)
        return Shown(layout, ChatBar(header, title, waking = false), fontScale)
    }

    private var shown by mutableStateOf(bar(AppLayout.Sidebar, ""))

    private fun show(first: Shown, actions: ChatScreenActions = ChatScreenActions()) {
        shown = first
        rule.setContent {
            val density = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(density.density, shown.fontScale)) {
                DemoTheme(ThemeMode.Light) {
                    Box(Modifier.width(shown.width).height(780.dp)) {
                        ChatContent(
                            ChatScreenState(shown.bar, emptyList(), false, ChatBottom(false, null, null)),
                            ChatLive({ null }, { ComposerDraft() }, { ChatPreviewData.composerThinking }, { null }),
                            actions,
                            shown.layout,
                            shown.layout.messageStyle(),
                        )
                    }
                }
            }
        }
    }

    private fun bounds(tag: String): DpRect = rule.onNodeWithTag(tag, useUnmergedTree = true).getBoundsInRoot()

    private fun assertWhole(text: String, where: String) {
        val results = mutableListOf<TextLayoutResult>()
        rule
            .onNode(hasText(text) and hasAnyAncestor(hasTestTag("model_title")), useUnmergedTree = true)
            .fetchSemanticsNode()
            .config
            .getOrNull(SemanticsActions.GetTextLayoutResult)
            ?.action
            ?.invoke(results)
        val layout = results.single()
        assertFalse("$text is cut: $where", (0 until layout.lineCount).any { layout.isLineEllipsized(it) })
    }

    @Test fun aStoredChatHasItsMenuInBothLayouts() {
        var opened = 0
        show(bar(AppLayout.Sidebar, "Trip plan"), ChatScreenActions(onChatActions = { opened++ }))
        for (layout in AppLayout.entries) {
            shown = bar(layout, "Trip plan")
            val menu = rule.onNodeWithContentDescription("Chat options").assertIsDisplayed()
            assertEquals(DemoSize.target, menu.getBoundsInRoot().width)
            assertEquals(DemoSize.target, menu.getBoundsInRoot().height)
            menu.performClick()
        }
        assertEquals(2, opened)
    }

    @Test fun aChatThatIsNotStoredHasNoMenu() {
        show(bar(AppLayout.Sidebar, ""))
        for (layout in AppLayout.entries) {
            shown = bar(layout, "")
            rule.onNodeWithTag("model_title").assertIsDisplayed()
            rule.onNodeWithContentDescription("Chat options").assertDoesNotExist()
        }
    }

    @Test fun theTitleFillsTheBarBetweenItsActions() {
        show(bar(AppLayout.Sidebar, "Trip plan"))
        for (fontScale in listOf(1f, 2f)) {
            for (downloading in listOf(false, true)) {
                val at = "font $fontScale, downloading $downloading"
                shown = bar(AppLayout.Sidebar, "Trip plan", downloading = downloading, fontScale = fontScale)
                assertEquals(
                    at,
                    // three actions and the gap between two of them, the gutters, and the title's gap on each side
                    (WIDTH - DemoSize.target * 3 - DemoSpacing.block - DemoSpacing.gutter * 2 - DemoSpacing.compact * 2)
                        .value,
                    bounds("model_title").width.value,
                    1f,
                )
                shown = bar(AppLayout.ChatList, "Trip plan", downloading = downloading, fontScale = fontScale)
                val menu = rule.onNodeWithContentDescription("Chat options").getBoundsInRoot()
                assertEquals(at, (menu.left - DemoSpacing.compact).value, bounds("model_title").right.value, 1f)
            }
        }
    }

    @Test fun everyCatalogModelsNameIsWholeBesideTheMenuAndTheRing() {
        show(bar(AppLayout.Sidebar, "Trip plan"))
        val names = Catalog.suggested.map { it.realName }
        for (layout in AppLayout.entries) {
            for (model in names) assertWholeHoweverShown(layout, model)
        }
    }

    private fun assertWholeHoweverShown(layout: AppLayout, model: String) {
        for (fontScale in listOf(1f, 2f)) {
            for (downloading in listOf(false, true)) {
                for (title in listOf("Trip plan", "")) {
                    shown = bar(layout, title, model, downloading, fontScale)
                    assertWhole(model, "$layout, font $fontScale, downloading $downloading, title \"$title\"")
                }
            }
        }
    }

    @Test fun theRingIsInsideTheTitlesPill() {
        show(bar(AppLayout.Sidebar, "Trip plan", downloading = true))
        for (layout in AppLayout.entries) {
            for (fontScale in listOf(1f, 2f)) {
                for (title in listOf("Trip plan", "")) {
                    shown = bar(layout, title, downloading = true, fontScale = fontScale)
                    val pill = bounds("model_title")
                    val ring = bounds("download_ring")
                    val at = "$layout, font $fontScale, title \"$title\": $ring in $pill"
                    assertTrue(at, ring.left >= pill.left && ring.right <= pill.right)
                    assertTrue(at, ring.top >= pill.top && ring.bottom <= pill.bottom)
                }
            }
        }
    }

    @Test fun thePercentageIsOneWholeLineAtAnyFontAndProgress() {
        show(bar(AppLayout.Sidebar, "Trip plan"))
        val names = Catalog.suggested.map { it.realName }
        for (layout in AppLayout.entries) {
            for (fontScale in listOf(1f, 1.3f, 2f)) {
                for (percent in listOf("41%", "100%")) {
                    for (model in names) assertPercentageWhole(layout, fontScale, percent, model)
                }
            }
        }
    }

    /**
     * The percentage is as tall as in a window with room to spare, so it is one line, and all of it is inside the pill,
     * on a small phone too.
     */
    private fun assertPercentageWhole(layout: AppLayout, fontScale: Float, percent: String, model: String) {
        val header = ChatPreviewData.header(model, 0.41f, "$percent · about 2 min")
        val narrow = Shown(layout, ChatBar(header, "Trip plan", waking = false), fontScale)
        shown = narrow.copy(width = 800.dp)
        val whole = bounds("download_ring")
        for (width in listOf(WIDTH, SMALLEST)) {
            shown = narrow.copy(width = width)
            val ring = bounds("download_ring")
            val at = "$layout, $width, font $fontScale, $percent beside $model"
            assertEquals(at, whole.height.value, ring.height.value, 1f)
            assertTrue(at, ring.left + whole.width <= bounds("model_title").right)
        }
    }

    @Test fun aScreenReaderHearsTheRingOnItsOwnWithItsProgress() {
        show(bar(AppLayout.Sidebar, "Trip plan", downloading = true))
        // its own stop in the merged tree, the one a screen reader walks: the title's button doesn't swallow it
        rule
            .onNodeWithTag("download_ring")
            .assert(hasContentDescriptionExactly("Arriving · $ARRIVING"))
            .assert(
                SemanticsMatcher.expectValue(
                    SemanticsProperties.ProgressBarRangeInfo,
                    ProgressBarRangeInfo(0.41f, 0f..1f),
                ),
            )
        rule
            .onNodeWithTag("model_title")
            .assert(SemanticsMatcher.keyNotDefined(SemanticsProperties.ContentDescription))
        rule.onNodeWithText("41%").assertDoesNotExist()
    }

    private companion object {
        val WIDTH: Dp = 360.dp
        val SMALLEST: Dp = 320.dp
        const val ARRIVING = "41% · about 2 min"
    }
}
