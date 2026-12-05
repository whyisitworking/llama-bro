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
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextEquals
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
import com.suhel.llamabro.demo.models.Format
import com.suhel.llamabro.demo.text.DOT
import com.suhel.llamabro.demo.text.english
import com.suhel.llamabro.demo.text.englishOrNull
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * The chat's top bar on a 360 dp phone (D224): the menu only a stored chat has, and the title's pill with the model's
 * name whole, in both layouts, at the usual font size and at twice it; and the download's ring, inside the pill or, at
 * a large font, in a strip under the bar.
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35], qualifiers = "w800dp-h800dp")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ChatTopBarTest {
    @get:Rule val rule = createComposeRule()

    private data class Shown(
        val layout: AppLayout,
        val bar: ChatBar,
        val fontScale: Float,
        val width: Dp = WIDTH,
        val rows: List<ChatItem> = emptyList(),
    )

    private fun bar(
        layout: AppLayout,
        title: String,
        model: String = "Qwen3.5 0.8B",
        downloading: Boolean = false,
        fontScale: Float = 1f,
    ): Shown {
        val header =
            if (downloading) {
                ChatPreviewData.header(
                    model,
                    0.41f,
                    "41%",
                    "about 2 min",
                )
            } else {
                ChatPreviewData.header(model)
            }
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
                            ChatScreenState(shown.bar, shown.rows, false, ChatBottom(false, null, null)),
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
        val layout = titleLayout(text)
        assertFalse("$text is cut: $where", (0 until layout.lineCount).any { layout.isLineEllipsized(it) })
    }

    private fun titleLayout(text: String): TextLayoutResult {
        val results = mutableListOf<TextLayoutResult>()
        rule
            .onNode(hasText(text) and hasAnyAncestor(hasTestTag("model_title")), useUnmergedTree = true)
            .fetchSemanticsNode()
            .config
            .getOrNull(SemanticsActions.GetTextLayoutResult)
            ?.action
            ?.invoke(results)
        return results.single()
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
            for (title in listOf("Trip plan", "")) {
                shown = bar(layout, title, downloading = true)
                val pill = bounds("model_title")
                val ring = bounds("download_ring")
                val at = "$layout, title \"$title\": $ring in $pill"
                assertTrue(at, ring.left >= pill.left && ring.right <= pill.right)
                assertTrue(at, ring.top >= pill.top && ring.bottom <= pill.bottom)
                rule.onNodeWithTag("download_strip").assertDoesNotExist()
            }
        }
    }

    @Test fun atALargeFontThePillHoldsOnlyTheModelsNameWhileItDownloads() {
        show(bar(AppLayout.Sidebar, "Trip plan", downloading = true, fontScale = 2f))
        for (layout in AppLayout.entries) {
            for (fontScale in LARGE) {
                for (title in listOf("Trip plan", "")) {
                    shown = bar(layout, title, downloading = true, fontScale = fontScale)
                    rule.onNodeWithTag("model_title").assertTextEquals("Qwen3.5 0.8B")
                    rule.onNodeWithTag("download_ring", useUnmergedTree = true).assertDoesNotExist()
                }
                rule.onNodeWithContentDescription("Chat options").assertDoesNotExist()
                // the chat's name comes back once the model is here, and its menu never went
                shown = bar(layout, "Trip plan", downloading = true, fontScale = fontScale)
                rule.onNodeWithContentDescription("Chat options").assertIsDisplayed()
                shown = bar(layout, "Trip plan", fontScale = fontScale)
                rule.onNodeWithTag("model_title").assertTextEquals("Trip plan", "Qwen3.5 0.8B")
                rule.onNodeWithTag("download_strip").assertDoesNotExist()
            }
        }
    }

    @Test fun atALargeFontNoModelsNameBreaksInsideAWordWhileItDownloads() {
        show(bar(AppLayout.Sidebar, "Trip plan"))
        for (layout in AppLayout.entries) {
            for (fontScale in LARGE) {
                for (model in Catalog.suggested.map { it.realName }) {
                    shown = bar(layout, "Trip plan", model, downloading = true, fontScale = fontScale)
                    val lines = titleLayout(model)
                    val breaks = (0 until lines.lineCount - 1).map { model[lines.getLineEnd(it) - 1] }
                    assertTrue("$model, $layout, font $fontScale", breaks.all { it == ' ' })
                }
            }
        }
    }

    @Test fun atALargeFontTheStripUnderTheBarIsAWholeButtonThatOpensTheSwitcher() {
        var opened = 0
        val actions = ChatScreenActions(onSwitcher = { opened++ })
        show(bar(AppLayout.Sidebar, "Trip plan", downloading = true, fontScale = 2f), actions)
        for (layout in AppLayout.entries) {
            for (fontScale in LARGE) {
                shown = bar(layout, "Trip plan", downloading = true, fontScale = fontScale)
                val strip = rule.onNodeWithTag("download_strip")
                val at = strip.getBoundsInRoot()
                assertTrue("$at is a whole target", at.height >= DemoSize.target && at.width >= DemoSize.target)
                assertTrue("$at is under the pill", at.top >= bounds("model_title").bottom)
                strip
                    .assert(hasContentDescriptionExactly(listOf("Downloading", "41%", "about 2 min").joinToString(DOT)))
                    .assert(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Button))
                    .assert(
                        SemanticsMatcher.expectValue(
                            SemanticsProperties.ProgressBarRangeInfo,
                            ProgressBarRangeInfo(0.41f, 0f..1f),
                        ),
                    ).performClick()
                bounds("download_words")
            }
        }
        assertEquals(AppLayout.entries.size * LARGE.size, opened)
    }

    @Test fun messagesStartBelowTheStrip() {
        show(bar(AppLayout.Sidebar, "Trip plan", downloading = true, fontScale = 2f))
        for (layout in AppLayout.entries) {
            shown =
                bar(layout, "Trip plan", downloading = true, fontScale = 2f).copy(rows = ChatPreviewData.held)
            rule.waitForIdle()
            assertTrue("$layout", bounds("user_message").top >= bounds("download_strip").bottom)
        }
    }

    @Test fun theStripsWordsAreWholeOnASmallPhone() {
        show(bar(AppLayout.Sidebar, "Trip plan"))
        for (fontScale in LARGE) {
            val header = ChatPreviewData.header("Qwen3.5 0.8B", 1f, "100%", "about 1 s")
            shown = Shown(AppLayout.Sidebar, ChatBar(header, "Trip plan", waking = false), fontScale, SMALLEST)
            val words = bounds("download_words")
            assertTrue("$words, font $fontScale", words.right <= SMALLEST - DemoSpacing.gutter)
        }
    }

    @Test fun theStripSaysHowFarTheDownloadIsAndAStillOneHasItsRingAlone() {
        val arriving = ChatPreviewData.header("Qwen3.5 0.8B", 0.42f, "42%", "about 2 min")
        assertEquals(
            Triple(0.42f, "Downloading\u00A0· 42%", "Downloading\u00A0· 42%\u00A0· about 2 min"),
            StripDownload.of(arriving)?.inEnglish(),
        )
        val still = ChatPreviewData.header("Qwen3.5 0.8B", 0.42f)
        assertEquals(Triple(0.42f, null, "Arriving"), StripDownload.of(still)?.inEnglish())
        assertNull(StripDownload.of(ChatPreviewData.header("Qwen3.5 0.8B")))
    }

    @Test fun thePercentageIsOneWholeLineAtAnyFontAndProgress() {
        show(bar(AppLayout.Sidebar, "Trip plan"))
        val names = Catalog.suggested.map { it.realName }
        for (layout in AppLayout.entries) {
            for (fontScale in listOf(0.85f, 1f, 1.2f)) {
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
        val header = ChatPreviewData.header(model, 0.41f, percent, "about 2 min")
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
            .assert(hasContentDescriptionExactly(listOf("Arriving", "41%", "about 2 min").joinToString(DOT)))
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

        /** Where the app's large-text layouts start, and the largest font Android has. */
        val LARGE = listOf(1.3f, 2f)
    }
}

private fun StripDownload.inEnglish() = Triple(fraction, words.englishOrNull, label.english)
