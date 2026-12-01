package com.suhel.llamabro.demo.ui.models

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.suhel.llamabro.demo.designsystem.components.ConfirmInPlace
import com.suhel.llamabro.demo.designsystem.components.DemoIcons
import com.suhel.llamabro.demo.designsystem.components.DownloadRing
import com.suhel.llamabro.demo.designsystem.components.GroupedList
import com.suhel.llamabro.demo.designsystem.components.IconAction
import com.suhel.llamabro.demo.designsystem.components.ListRow
import com.suhel.llamabro.demo.designsystem.components.Notice
import com.suhel.llamabro.demo.designsystem.components.PrimaryButton
import com.suhel.llamabro.demo.designsystem.components.RowAction
import com.suhel.llamabro.demo.designsystem.components.RowCard
import com.suhel.llamabro.demo.designsystem.components.TextAction
import com.suhel.llamabro.demo.designsystem.components.TopBar
import com.suhel.llamabro.demo.designsystem.foundation.DemoSize
import com.suhel.llamabro.demo.designsystem.foundation.DemoSpacing
import com.suhel.llamabro.demo.designsystem.foundation.DemoType
import com.suhel.llamabro.demo.designsystem.foundation.LocalDemoColors
import com.suhel.llamabro.demo.designsystem.layout.Inline
import com.suhel.llamabro.demo.designsystem.layout.Screen
import com.suhel.llamabro.demo.designsystem.layout.Section
import com.suhel.llamabro.demo.designsystem.layout.Stack
import com.suhel.llamabro.demo.designsystem.patterns.models.DownloadPanel
import com.suhel.llamabro.demo.designsystem.patterns.models.DownloadStage
import com.suhel.llamabro.demo.models.Format
import com.suhel.llamabro.demo.ui.Screens
import com.suhel.llamabro.hub.HfModel

/** Where the Downloads page leads. */
@Immutable
class DownloadsNav(
    val onBack: () -> Unit,
    /** Opens Models: to find one, or to free space. */
    val onModels: () -> Unit,
    val onChatWith: (HfModel) -> Unit,
)

/** What the page's controls do. */
@Immutable
class DownloadsActions(
    val onToggle: (DownloadItem) -> Unit = {},
    val onCancel: (ModelEntry) -> Unit = {},
    val onRemove: (DownloadItem) -> Unit = {},
    val onDismissProblem: () -> Unit = {},
)

/** The Downloads page over its view model. */
@Composable
fun DownloadsRoute(screens: Screens, nav: DownloadsNav) {
    val vm = viewModel(key = "downloads") { screens.downloadsViewModel() }
    val page by vm.page.collectAsStateWithLifecycle()
    val problem by vm.problem.collectAsStateWithLifecycle()
    val question by vm.downloads.question.collectAsStateWithLifecycle()
    val actions =
        remember(vm) {
            DownloadsActions(vm::toggle, vm.downloads::cancel, vm::remove, vm::dismissProblem)
        }
    DownloadsScreen(page, problem, nav, actions)
    question?.let { CancelDialog(it, vm.downloads::confirm, vm.downloads::keep) }
}

/**
 * The Downloads page: Arriving, Needs you, Arrived and Storage, each hidden when it has nothing. With nothing in the
 * first three it says what the page is for and offers to find a model. Removing a stopped download asks in its place.
 */
@Composable
fun DownloadsScreen(page: DownloadsPage?, problem: Problem?, nav: DownloadsNav, actions: DownloadsActions) {
    var asking by rememberSaveable { mutableStateOf<String?>(null) }
    BackHandler(enabled = asking != null) { asking = null }
    Screen(topBar = { TopBar("Downloads", nav.onBack) }, modifier = Modifier.testTag("downloads")) {
        problem?.let { Notice(it.text, action = TextAction("OK", actions.onDismissProblem), lead = it.lead) }
        if (page != null) {
            if (page.isEmpty) {
                Notice("Nothing arriving. Models you get show here while they download.")
                PrimaryButton("Find a model", nav.onModels)
            }
            Arriving(page.arriving, actions)
            NeedsYou(page.needsYou, asking, { asking = it }, actions)
            Arrived(page.arrived, nav.onChatWith)
            page.storage?.let { storage ->
                Section("Storage") {
                    val used = Format.storage(storage.usedBytes)
                    val free = Format.storage(storage.freeBytes)
                    GroupedList { row { ListRow("$used used · $free free", onClick = nav.onModels, chevron = true) } }
                }
            }
        }
    }
}

@Composable
private fun ColumnScope.Arriving(items: List<DownloadItem>, actions: DownloadsActions) {
    if (items.isEmpty()) return
    Section(ARRIVING) {
        for (item in items) {
            DownloadCard(item.entry.name) {
                DownloadPanel(item.view, { actions.onToggle(item) }, { actions.onCancel(item.entry) })
            }
        }
    }
}

@Composable
private fun ColumnScope.NeedsYou(
    items: List<DownloadItem>,
    asking: String?,
    onAsk: (String?) -> Unit,
    actions: DownloadsActions,
) {
    if (items.isEmpty()) return
    Section(NEEDS_YOU) {
        for (item in items) {
            val key = item.entry.key.toString()
            RowCard {
                ConfirmInPlace(
                    asking = asking == key,
                    question = "Remove this download?",
                    confirm =
                        TextAction("Remove") {
                            onAsk(null)
                            actions.onRemove(item)
                        },
                    onCancel = { onAsk(null) },
                    detail = "The part that has arrived will be deleted.",
                ) {
                    Stopped(item, { actions.onToggle(item) }, { onAsk(key) })
                }
            }
        }
    }
}

@Composable
private fun Stopped(item: DownloadItem, onRetry: () -> Unit, onRemove: () -> Unit) {
    Stack(DemoSpacing.inline, Modifier.padding(DemoSpacing.item)) {
        Text(item.entry.name, color = LocalDemoColors.current.ink, style = DemoType.title)
        Text(item.view.detail, color = LocalDemoColors.current.muted, style = DemoType.bodySmall)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(DemoSpacing.item)) {
            RowAction(TextAction("Try again", onRetry))
            RowAction(TextAction("Remove", onRemove))
        }
    }
}

@Composable
private fun ColumnScope.Arrived(models: List<ArrivedModel>, onChatWith: (HfModel) -> Unit) {
    if (models.isEmpty()) return
    Section("Arrived") {
        GroupedList {
            for (model in models) {
                row { ListRow(model.name, subtitle = "Start a chat", onClick = { onChatWith(model.key) }) }
            }
        }
    }
}

@Composable
private fun DownloadCard(name: String, content: @Composable () -> Unit) {
    RowCard {
        Stack(DemoSpacing.inline, Modifier.padding(DemoSpacing.item)) {
            Text(name, color = LocalDemoColors.current.ink, style = DemoType.title)
            content()
        }
    }
}

/**
 * The Models page's strip over its groups: up to two downloads, then how many more. All of it opens Downloads, where
 * they are paused, cancelled and tried again.
 */
@Composable
internal fun DownloadsStrip(items: List<DownloadItem>, onOpen: () -> Unit, modifier: Modifier = Modifier) {
    if (items.isEmpty()) return
    // what needs the person is never the one left out
    val ordered = items.sortedByDescending { it.needsYou }
    RowCard(modifier.testTag(MODELS_STRIP), onClick = onOpen) {
        Stack(DemoSpacing.block, Modifier.padding(DemoSpacing.item)) {
            for (item in ordered.take(STRIP_ROWS)) StripRow(item)
            val more = items.size - STRIP_ROWS
            if (more > 0) {
                Text("and $more more", color = LocalDemoColors.current.muted, style = DemoType.bodySmall)
            }
        }
    }
}

@Composable
private fun StripRow(item: DownloadItem) {
    val colors = LocalDemoColors.current
    Inline(DemoSpacing.block) {
        DownloadRing(item.view.fraction, frozen = item.view.stage != DownloadStage.Downloading)
        Stack(DemoSpacing.none) {
            Text(item.entry.name, color = colors.ink, style = DemoType.bodyMedium)
            val ink = if (item.needsYou) colors.danger else colors.muted
            Text(item.view.detail, color = ink, style = DemoType.bodySmall)
        }
    }
}

/** The way to Downloads from the Models bar: ringed while one downloads, with a dot while one needs the person. */
@Composable
internal fun DownloadsAction(glance: DownloadsGlance, onOpen: () -> Unit) {
    Box(contentAlignment = Alignment.Center) {
        IconAction(
            DemoIcons.Download,
            "Downloads",
            onOpen,
            Modifier.testTag(MODELS_DOWNLOADS),
            mark = NEEDS_YOU.takeIf { glance.needsYou },
        )
        if (glance.moving) {
            // its own meaning would cover the button's for a screen reader, which is drawn under it at the same size
            DownloadRing(glance.fraction ?: 0f, Modifier.clearAndSetSemantics {}, size = DemoSize.target)
        }
    }
}

internal const val MODELS_STRIP = "models_strip"
internal const val MODELS_DOWNLOADS = "models_downloads"
private const val STRIP_ROWS = 2
