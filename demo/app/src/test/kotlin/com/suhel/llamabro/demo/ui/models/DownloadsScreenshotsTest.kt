package com.suhel.llamabro.demo.ui.models

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.suhel.llamabro.demo.designsystem.patterns.models.DownloadStage
import com.suhel.llamabro.demo.models.Catalog
import com.suhel.llamabro.demo.text.asUiText
import com.suhel.llamabro.demo.ui.Shots
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** The Downloads page, and Models' offers and strip (D226). */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w360dp-h1600dp-xhdpi")
class DownloadsScreenshotsTest : Shots() {
    private val offered = Catalog.suggested.map(ModelEntry::of)

    private fun item(at: Int, stage: DownloadStage, fraction: Float, detail: String): DownloadItem {
        val entry = ModelEntry.downloading(Catalog.suggested[at].key, null)
        return DownloadItem(
            entry,
            DownloadLine(stage, "Q4_K_M", fraction, detail.asUiText()),
            (fraction * GB).toLong(),
            GB,
        )
    }

    private val running = item(1, DownloadStage.Downloading, 0.4f, "1.0 of 2.5\u00A0GB · 6\u00A0min left")
    private val waiting = item(2, DownloadStage.Waiting, 0f, "after Gemma 3 4B")
    private val paused = item(4, DownloadStage.Paused, 0.6f, "3.5 of 5.8\u00A0GB")
    private val failed = item(3, DownloadStage.Stopped, 0.5f, "The connection dropped · 1.0 of 2.0\u00A0GB kept")
    private val storage = StorageInfo(3_400_000_000, 4_200_000_000)

    private val busy =
        DownloadsPage(
            listOf(running, waiting, paused),
            listOf(failed),
            listOf(ArrivedModel(Catalog.suggested[0].key, "Qwen3.5 0.8B", chats = true)),
            storage,
        )

    @Composable
    private fun Page(
        page: DownloadsPage,
        height: Dp = 1000.dp,
        problem: Problem? = null,
        question: CancelQuestion? = null,
    ) {
        Box(Modifier.height(height)) {
            DownloadsScreen(page, problem, DownloadsNav({}, {}, {}), DownloadsActions(), question)
        }
    }

    /** What a stopped download's ✕ asks. */
    private val question =
        CancelQuestion(
            failed.entry.key!!,
            DownloadViews.removing(failed.entry.name, arrived = true),
            stopped = true,
            row = ModelEntry.listKey(failed.entry),
        )

    @Test fun everyGroup() = capture("Downloads-Busy") { Page(busy) }

    @Test fun everyGroupLargeFont() = capture("Downloads-Busy-LargeFont", fontScale = 2f) { Page(busy, 1600.dp) }

    @Test fun askingToRemove() =
        capture("Downloads-Asking") {
            Page(DownloadsPage(needsYou = listOf(failed), storage = storage), 480.dp, question = question)
        }

    @Test fun askingToRemoveLargeFont() =
        capture("Downloads-Asking-LargeFont", 2f) {
            Page(DownloadsPage(needsYou = listOf(failed), storage = storage), 900.dp, question = question)
        }

    @Test fun nothingArrivingAndACancelThatFailed() =
        capture("Downloads-Empty") {
            Page(
                DownloadsPage(storage = storage),
                520.dp,
                Problem("Couldn't cancel the download of Gemma 3 4B.".asUiText(), "Try again.".asUiText()),
            )
        }

    @Composable
    private fun Models(browse: Browse, items: List<DownloadItem> = emptyList(), height: Dp = 900.dp) {
        val page =
            ModelsPage(browse, SearchView("", emptyList(), emptyList(), HubAnswer.Idle), false, false)
        Box(Modifier.height(height)) {
            ModelsScreen(
                page,
                ModelsActions(),
                onBack = null,
                onSettings = {},
                pick = { entry, modifier -> EntryPick(entry, ModelsPreviewData.well, {}, {}, modifier) },
                strip = { DownloadsStrip(items, {}, it) },
                downloadsAction = { DownloadsAction(DownloadsGlance.of(items), {}) },
            ) { entry, _, modifier ->
                EntryRow(entry, ModelsPreviewData.well, entry.size, null, null, {}, {}, {}, modifier)
            }
        }
    }

    private val first =
        Browse(
            intro = true,
            downloading = emptyList(),
            onPhone = emptyList(),
            storage = null,
            suggested = offered.subList(1, 4),
            shortOnMemory = null,
            pick = offered[2],
            tooBig = listOf(offered[4], offered[5]),
        ).let { it.copy(suggested = listOf(offered[0], offered[3], offered[1])) }

    private val openFold = { rule.onNodeWithTag(MODELS_TOO_BIG).performClick().let {} }

    @Test fun firstRun() = capture("Models-Pick") { Models(first) }

    @Test fun firstRunLargeFont() = capture("Models-Pick-LargeFont", fontScale = 2f) { Models(first, height = 1600.dp) }

    @Test fun tooBigOpen() = capture("Models-TooBig", act = openFold) { Models(first) }

    @Test fun shortOnMemory() =
        capture("Models-ShortOnMemory") {
            val small = first.copy(pick = offered[0], shortOnMemory = offered[0], suggested = emptyList())
            Models(small, height = 640.dp)
        }

    private val later =
        Browse(
            intro = false,
            downloading = listOf(running.entry),
            onPhone = listOf(ModelEntry.of(ModelsPreviewData.deepOnPhone)),
            storage = storage,
            suggested = listOf(offered[0]),
            shortOnMemory = null,
        )

    @Test fun stripWithAFailure() =
        capture("Models-Strip") { Models(later, listOf(running, waiting, paused, failed), 760.dp) }

    @Test fun stripLargeFont() =
        capture("Models-Strip-LargeFont", fontScale = 2f) { Models(later, listOf(running, failed), 1300.dp) }

    private companion object {
        const val GB = 1_000_000_000L
    }
}
