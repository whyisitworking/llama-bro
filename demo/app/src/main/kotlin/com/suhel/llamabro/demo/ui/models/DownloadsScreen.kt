package com.suhel.llamabro.demo.ui.models

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.suhel.llamabro.demo.R
import com.suhel.llamabro.demo.designsystem.components.DemoIcons
import com.suhel.llamabro.demo.designsystem.components.DividerInset
import com.suhel.llamabro.demo.designsystem.components.DownloadRing
import com.suhel.llamabro.demo.designsystem.components.GroupedList
import com.suhel.llamabro.demo.designsystem.components.IconAction
import com.suhel.llamabro.demo.designsystem.components.ListRow
import com.suhel.llamabro.demo.designsystem.components.Notice
import com.suhel.llamabro.demo.designsystem.components.PageIntro
import com.suhel.llamabro.demo.designsystem.components.RowAction
import com.suhel.llamabro.demo.designsystem.components.TextAction
import com.suhel.llamabro.demo.designsystem.components.TopBar
import com.suhel.llamabro.demo.designsystem.foundation.DemoSize
import com.suhel.llamabro.demo.designsystem.layout.PageActionBar
import com.suhel.llamabro.demo.designsystem.layout.Screen
import com.suhel.llamabro.demo.designsystem.layout.Section
import com.suhel.llamabro.demo.designsystem.patterns.models.DownloadRow
import com.suhel.llamabro.demo.designsystem.patterns.models.DownloadsCard
import com.suhel.llamabro.demo.models.Format
import com.suhel.llamabro.demo.text.resolve
import com.suhel.llamabro.demo.text.uiText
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
    /** The ✕: cancels, or asks first, answered by [onConfirm] or [onKeep]. */
    val onCancel: (DownloadItem) -> Unit = {},
    val onConfirm: () -> Unit = {},
    val onKeep: () -> Unit = {},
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
            DownloadsActions(
                vm::toggle,
                vm::cancel,
                vm.downloads::confirm,
                vm.downloads::keep,
                vm::dismissProblem,
            )
        }
    DownloadsScreen(page, problem, nav, actions, question)
}

/**
 * The Downloads page: Arriving, Needs you, Arrived and Storage, each hidden when it has nothing. With nothing in the
 * first three it says what the page is for and offers to find a model. Removing a stopped download asks in its place.
 */
@Composable
fun DownloadsScreen(
    page: DownloadsPage?,
    problem: Problem?,
    nav: DownloadsNav,
    actions: DownloadsActions,
    /** What a ✕ asks, in its row. */
    question: CancelQuestion? = null,
) {
    BackHandler(enabled = question != null, onBack = actions.onKeep)
    Screen(
        topBar = { TopBar(stringResource(R.string.common_downloads), nav.onBack) },
        modifier = Modifier.testTag("downloads"),
        bottomBar = {
            if (page?.isEmpty == true) PageActionBar(stringResource(R.string.models_find_a_model), nav.onModels)
        },
    ) {
        problem?.let { Notice(it.text.resolve(), lead = it.lead.resolve(), onClose = actions.onDismissProblem) }
        if (page != null) {
            if (page.isEmpty) PageIntro(stringResource(R.string.models_downloads_intro))
            Downloads(stringResource(R.string.common_arriving), page.arriving, actions, question)
            Downloads(NEEDS_YOU.resolve(), page.needsYou, actions, question)
            Arrived(page.arrived, nav.onChatWith)
            page.storage?.let { storage ->
                Section(stringResource(R.string.models_storage)) {
                    val used = Format.storageText(storage.usedBytes)
                    val free = Format.storageText(storage.freeBytes)
                    GroupedList {
                        row {
                            ListRow(
                                Format
                                    .dottedText(
                                        uiText(R.string.models_used, used),
                                        uiText(R.string.models_free, free),
                                    ).resolve(),
                                onClick = nav.onModels,
                                chevron = true,
                            )
                        }
                    }
                }
            }
        }
    }
}

/** One list of downloads, the same rows whether they are arriving or need the person. */
@Composable
private fun ColumnScope.Downloads(
    label: String,
    items: List<DownloadItem>,
    actions: DownloadsActions,
    question: CancelQuestion?,
) {
    if (items.isEmpty()) return
    Section(label) {
        GroupedList(dividerInset = DividerInset.Ring) {
            for (item in items) {
                val key = ModelEntry.listKey(item.entry)
                row(key) {
                    DownloadRow(
                        item.entry.name,
                        item.view.view(),
                        onToggle = { actions.onToggle(item) },
                        onCancel = { actions.onCancel(item) },
                        question = question?.takeIf { it.row == key }?.asked(actions.onConfirm, actions.onKeep),
                    )
                }
            }
        }
    }
}

@Composable
private fun ColumnScope.Arrived(models: List<ArrivedModel>, onChatWith: (HfModel) -> Unit) {
    if (models.isEmpty()) return
    Section(stringResource(R.string.models_arrived)) {
        GroupedList {
            for (model in models) {
                row(model.key) {
                    ListRow(
                        model.name,
                        subtitle = stringResource(R.string.common_on_this_phone),
                        // a model no chat can use (an embedder) has nothing to start
                        end =
                            if (model.chats) {
                                {
                                    RowAction(
                                        TextAction(
                                            stringResource(R.string.common_start_a_chat),
                                        ) { onChatWith(model.key) },
                                    )
                                }
                            } else {
                                null
                            },
                    )
                }
            }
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
    val more = items.size - STRIP_ROWS
    DownloadsCard(
        ordered.take(STRIP_ROWS).map { it.entry.name to it.view.view() },
        if (more > 0) pluralStringResource(R.plurals.models_and_more, more, more) else null,
        onOpen,
        modifier.testTag(MODELS_STRIP),
    )
}

/** The way to Downloads from the Models bar: ringed while one downloads, with a dot while one needs the person. */
@Composable
internal fun DownloadsAction(glance: DownloadsGlance, onOpen: () -> Unit) {
    Box(contentAlignment = Alignment.Center) {
        IconAction(
            DemoIcons.Download,
            stringResource(R.string.common_downloads),
            onOpen,
            Modifier.testTag(MODELS_DOWNLOADS),
            mark = NEEDS_YOU.resolve().takeIf { glance.needsYou },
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
