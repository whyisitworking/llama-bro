package com.suhel.llamabro.demo.ui.models

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.createSavedStateHandle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.paging.compose.collectAsLazyPagingItems
import com.suhel.llamabro.demo.ui.Screens
import com.suhel.llamabro.hub.HfModel

/**
 * The Models page: the stateful end. It owns the view model and the open row's card; each row asks the view model for
 * its own fit, size and state, so a late estimate or a progress tick recomposes that row alone. [onBack] is null when
 * nothing is under the page (a fresh install starts here); [onSettings] is null where Settings has another way in;
 * [onChatWith] opens a new chat on a model on the phone (the card's "Start a chat"); [onFirstGet] opens a new chat on
 * the model the first Get on a fresh install started.
 */
@Composable
fun ModelsRoute(
    screens: Screens,
    initialQuery: String,
    onBack: (() -> Unit)?,
    onChatWith: (HfModel) -> Unit,
    onFirstGet: (HfModel) -> Unit,
    onSettings: (() -> Unit)?,
    onDownloads: () -> Unit,
    /** Whether the intro shows, from the settings the shell has read; null when not known. */
    initialIntro: Boolean? = null,
) {
    val viewModel =
        viewModel(key = "models") { screens.modelsViewModel(initialQuery, initialIntro, createSavedStateHandle()) }
    ModelsHost(viewModel, onBack, onFirstGet, onSettings, onDownloads) { row ->
        ModelCardStack(
            screens,
            row,
            onStarted = viewModel::started,
            onDismiss = viewModel::dismiss,
            onChatWith = onChatWith,
            onExactFit = viewModel::exactFit,
        )
    }
}

/** The page over a view model: [card] draws the open row's card; each row reads its own flows. */
@Composable
internal fun ModelsHost(
    viewModel: ModelsViewModel,
    onBack: (() -> Unit)?,
    onFirstGet: (HfModel) -> Unit = {},
    onSettings: (() -> Unit)? = null,
    onDownloads: () -> Unit = {},
    card: @Composable (ModelEntry) -> Unit = {},
) {
    val browse by viewModel.browse.collectAsStateWithLifecycle()
    val intro by viewModel.intro.collectAsStateWithLifecycle()
    val search by viewModel.search.collectAsStateWithLifecycle()
    // Hugging Face's rows as the Pager holds them: drawn lazily in the list, so nearing the end asks for the next page
    val hubRows = viewModel.hubPages.collectAsLazyPagingItems()
    val filters by viewModel.filters.collectAsStateWithLifecycle()
    val nothingFits by viewModel.nothingFits.collectAsStateWithLifecycle()
    // the stored count is read, not observed: the load state that makes it matter recomposes this
    val hub =
        hubAnswer(
            search.query,
            hubRows.itemCount,
            hubRows.loadState,
            search.local.size,
            nothingFits,
            viewModel.refreshStored(hubRows.loadState),
        )
    val searching by viewModel.searching.collectAsStateWithLifecycle()
    val fetching by viewModel.fetching.collectAsStateWithLifecycle()
    val removing by viewModel.removal.question.collectAsStateWithLifecycle()
    val cancelQuestion by viewModel.downloads.question.collectAsStateWithLifecycle()
    val problem by viewModel.problem.collectAsStateWithLifecycle()
    val opened by viewModel.opened.collectAsStateWithLifecycle()
    val firstGet by rememberUpdatedState(onFirstGet)
    LaunchedEffect(viewModel) { viewModel.newChat.collect { firstGet(it) } }

    val actions =
        remember(viewModel) {
            ModelsActions(
                onQuery = viewModel::setQuery,
                onFocus = viewModel::setFocused,
                onSubmit = viewModel::submit,
                onRecent = viewModel::pickRecent,
                onLeaveSearch = viewModel::leaveSearch,
                onRetry = viewModel::retry,
                onRemove = { entry -> entry.libraryModel()?.let(viewModel.removal::ask) },
                onConfirmRemove = viewModel.removal::confirm,
                onDismissRemove = viewModel.removal::dismiss,
                onDismissProblem = viewModel::dismissProblem,
                onConfirmCancel = viewModel.downloads::confirm,
                onKeepDownload = viewModel.downloads::keep,
                onFilters = viewModel::setFilters,
            )
        }
    ModelsScreen(
        ModelsPage(
            browse,
            search.copy(hub = hub),
            searching,
            fetching,
            problem,
            removing,
            cancelQuestion,
            intro == true,
            filters,
        ),
        actions,
        onBack,
        onSettings = onSettings,
        hubRows = hubRows,
        pick = { entry, modifier -> PagePick(viewModel, entry, modifier) },
        // each reads the downloads itself, so a tick of one redraws it alone
        strip = { modifier ->
            val items by viewModel.downloadItems.collectAsStateWithLifecycle()
            DownloadsStrip(items, onDownloads, modifier)
        },
        downloadsAction = {
            val items by viewModel.downloadItems.collectAsStateWithLifecycle()
            DownloadsAction(DownloadsGlance.of(items), onDownloads)
        },
    ) { entry, fromHub, modifier -> PageRow(viewModel, entry, fromHub, modifier) }
    opened?.let { card(it) }
}

/**
 * One row over the view model: its fit, size and state on flows of their own, made in the row's own scope, so they
 * end when the row leaves the list. Each is kept for what it is figured from: the fit per file, the size per file or
 * repo, the state per repo.
 */
@Composable
private fun PageRow(viewModel: ModelsViewModel, entry: ModelEntry, fromHub: Boolean, modifier: Modifier) {
    val scope = rememberCoroutineScope()
    val fit by remember(ModelEntry.listKey(entry)) { viewModel.fit(entry, scope) }.collectAsStateWithLifecycle()
    val sizeKey = entry.key?.toString() ?: entry.repo.lowercase()
    val size by remember(sizeKey) { viewModel.size(entry, scope) }.collectAsStateWithLifecycle()
    // read whatever the row is, so the composition is one across a landing (page 11); a model on the phone says only
    // Default, and what its repo downloads is another row's (§3)
    val repoState by remember(entry.repo.lowercase()) { viewModel.state(entry, scope) }.collectAsStateWithLifecycle()
    val state = repoState.takeIf { !entry.onPhone }
    EntryRow(
        entry,
        fit,
        size,
        state,
        factOf(entry, fromHub),
        onClick = {
            // opening a Hub result keeps the query among the recent searches
            if (fromHub) viewModel.submit()
            viewModel.open(entry)
        },
        onToggle = { viewModel.downloads.toggle(entry) },
        onCancel = { viewModel.downloads.cancel(entry) },
        modifier = modifier,
    )
}

/** The pick over the view model: the card's own Get, with the notification permission a download asks for. */
@Composable
private fun PagePick(viewModel: ModelsViewModel, entry: ModelEntry, modifier: Modifier) {
    val scope = rememberCoroutineScope()
    val fit by remember(ModelEntry.listKey(entry)) { viewModel.fit(entry, scope) }.collectAsStateWithLifecycle()
    val get =
        rememberAskNotificationsThen(
            viewModel.asksForNotifications,
        ) { viewModel.getPick(entry)?.let(viewModel::started) }
    EntryPick(entry, fit, get, { viewModel.open(entry) }, modifier)
}
