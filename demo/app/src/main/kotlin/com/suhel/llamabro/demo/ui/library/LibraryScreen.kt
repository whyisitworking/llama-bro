package com.suhel.llamabro.demo.ui.library

import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.suhel.llamabro.demo.R
import com.suhel.llamabro.demo.designsystem.components.AskInPlace
import com.suhel.llamabro.demo.designsystem.components.DemoIcons
import com.suhel.llamabro.demo.designsystem.components.DividerInset
import com.suhel.llamabro.demo.designsystem.components.GroupScope
import com.suhel.llamabro.demo.designsystem.components.GroupedList
import com.suhel.llamabro.demo.designsystem.components.ListRow
import com.suhel.llamabro.demo.designsystem.components.Notice
import com.suhel.llamabro.demo.designsystem.components.PageIntro
import com.suhel.llamabro.demo.designsystem.components.RowDeleteAction
import com.suhel.llamabro.demo.designsystem.components.RowQuestion
import com.suhel.llamabro.demo.designsystem.components.SearchField
import com.suhel.llamabro.demo.designsystem.components.SectionNote
import com.suhel.llamabro.demo.designsystem.components.TextAction
import com.suhel.llamabro.demo.designsystem.components.TopBar
import com.suhel.llamabro.demo.designsystem.layout.PageActionBar
import com.suhel.llamabro.demo.designsystem.layout.Screen
import com.suhel.llamabro.demo.designsystem.layout.Section
import com.suhel.llamabro.demo.designsystem.layout.isLargeText
import com.suhel.llamabro.demo.designsystem.patterns.library.DocumentRemoval
import com.suhel.llamabro.demo.designsystem.patterns.library.DocumentRow
import com.suhel.llamabro.demo.designsystem.patterns.library.DocumentState
import com.suhel.llamabro.demo.designsystem.patterns.models.DownloadRow
import com.suhel.llamabro.demo.designsystem.patterns.models.DownloadStage
import com.suhel.llamabro.demo.library.TextImport
import com.suhel.llamabro.demo.models.Catalog
import com.suhel.llamabro.demo.text.resolve
import com.suhel.llamabro.demo.text.uiText
import com.suhel.llamabro.demo.ui.Screens
import com.suhel.llamabro.demo.ui.chat.PassageSheet
import com.suhel.llamabro.demo.ui.launchOr
import com.suhel.llamabro.demo.ui.models.CancelQuestion
import com.suhel.llamabro.demo.ui.models.DownloadLine
import com.suhel.llamabro.demo.ui.models.DownloadViews
import com.suhel.llamabro.demo.ui.models.view

/** What the Library page's controls do. */
class LibraryActions(
    /** Opens the system's file picker. */
    val onImport: () -> Unit = {},
    /** Asks (a document's id) or stops asking (null) whether to remove a document. */
    val onAskRemove: (String?) -> Unit = {},
    /** Removes the document with this id, once the question has been answered. */
    val onRemove: (String) -> Unit = {},
    /** Opens a document's text. */
    val onOpen: (String) -> Unit = {},
    /** The words in the search field changed. */
    val onSearch: (String) -> Unit = {},
    /** Opens a found passage. */
    val onOpenHit: (SearchHit) -> Unit = {},
    val onAskRemoveEmbedder: (Boolean) -> Unit = {},
    val onRemoveEmbedder: () -> Unit = {},
    /** Stops the import of the file with this id, or takes it out of the queue. */
    val onCancelImport: (String) -> Unit = {},
    val onDismissFailure: (String) -> Unit = {},
    val onRebuild: () -> Unit = {},
    val onGetEmbedder: () -> Unit = {},
    val onPauseEmbedder: () -> Unit = {},
    val onStopEmbedder: () -> Unit = {},
    /** Asks whether to remove the embedder's stopped download (true), or not to (false). */
    val onAskStopEmbedder: (Boolean) -> Unit = {},
    /** Asks the search to run again. */
    val onRetrySearch: () -> Unit = {},
    /** Closes the page's notice ([PageNotice]). */
    val onDismissNotice: () -> Unit = {},
    val onBack: (() -> Unit)? = null,
)

/**
 * The questions the page is asking now: which document, the embedder, or its stopped [download], is about to be
 * removed. The last two are apart, so that a download that lands never turns its question into the model's.
 */
data class Asking(val document: String? = null, val embedder: Boolean = false, val download: Boolean = false)

/** Whether what is asked about is still on [page]. */
private fun Asking.standsOn(page: LibraryPage): Boolean =
    when {
        document != null -> page.items.any { it.id == document }
        embedder -> page.embedder is EmbedderCard.Ready
        download -> (page.embedder as? EmbedderCard.Arriving)?.stopped == true
        else -> true
    }

/** The one question the page asks now, kept across rotation. */
@Stable
internal class LibraryQuestions(asking: Asking) {
    // the person's input: what they asked to remove, until it is answered or what it is about goes
    var asking by mutableStateOf(asking)

    companion object {
        val Saver =
            listSaver<LibraryQuestions, Any?>(
                save = { listOf(it.asking.document, it.asking.embedder, it.asking.download) },
                restore = { LibraryQuestions(Asking(it[0] as String?, it[1] as Boolean, it[2] as Boolean)) },
            )
    }
}

/**
 * The questions of [page], each of which goes with what it is about: a document, the embedder on the phone, or its
 * stopped download. One left behind would be asked of the next, or turn into another. Nothing goes before the page is
 * read, so that a rotation keeps it.
 */
@Composable
internal fun rememberQuestions(page: LibraryPage?): LibraryQuestions {
    val questions = rememberSaveable(saver = LibraryQuestions.Saver) { LibraryQuestions(Asking()) }
    val asking = questions.asking
    val stands =
        page == null || asking.standsOn(page)
    LaunchedEffect(stands) { if (!stands) questions.asking = Asking() }
    return questions
}

/**
 * The Library page, stateful (docs/design/demo-app.md §4): the library through its view model, the system's file
 * picker and the questions Remove asks, kept across rotation. [onBack] is null where the page is a tab.
 */
@Composable
fun LibraryScreen(screens: Screens, onBack: (() -> Unit)?) {
    val vm = viewModel(key = "library") { screens.libraryViewModel() }
    val page by vm.page.collectAsStateWithLifecycle()
    val unnamed = stringResource(R.string.library_the_file)
    val picker =
        rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { vm.import(it, unnamed) }
    val questions = rememberQuestions(page)
    // a question is answered or withdrawn: Back withdraws it before it leaves the page
    BackHandler(enabled = questions.asking != Asking()) { questions.asking = Asking() }
    val actions =
        remember(vm, picker, questions, onBack) {
            LibraryActions(
                onImport = { picker.launchOr(TextImport.PICKER_TYPES, vm::filePickerMissing) },
                onAskRemove = { questions.asking = Asking(document = it) },
                onRemove = {
                    questions.asking = Asking()
                    vm.remove(it)
                },
                onAskRemoveEmbedder = { questions.asking = Asking(embedder = it) },
                onRemoveEmbedder = {
                    questions.asking = Asking()
                    vm.removeEmbedder()
                },
                onOpen = vm::open,
                onSearch = vm::search,
                onOpenHit = vm::openHit,
                onCancelImport = vm::cancelImport,
                onDismissFailure = vm::dismissFailure,
                onRebuild = vm::rebuild,
                onGetEmbedder = vm::getEmbedder,
                onPauseEmbedder = vm::pauseEmbedder,
                onStopEmbedder = {
                    questions.asking = Asking()
                    vm.stopEmbedder()
                },
                onAskStopEmbedder = { questions.asking = Asking(download = it) },
                onRetrySearch = vm::retrySearch,
                onDismissNotice = vm::dismissNotice,
                onBack = onBack,
            )
        }
    val query by vm.query.collectAsStateWithLifecycle()
    LibraryContent(page, actions, asking = questions.asking, query = query)
    val found by vm.passage.collectAsStateWithLifecycle()
    found?.let { PassageSheet(it, onDismiss = { vm.openHit(null) }) }
    val opened by vm.document.collectAsStateWithLifecycle()
    opened?.let { DocumentSheet(it, onDismiss = { vm.open(null) }) }
}

/**
 * The Library page, stateless (docs/design/demo-app.md §4): a label, then a card of rows, the same grammar all the way
 * down. Documents, or how it works while there are none; the embedder's card; one note; and in the bar the page's one
 * primary, which is always the next step. Nothing shows before the library is read ([page] null).
 */
@Composable
fun LibraryContent(
    page: LibraryPage?,
    actions: LibraryActions,
    modifier: Modifier = Modifier,
    asking: Asking = Asking(),
    query: String = "",
) {
    Screen(
        topBar = { TopBar(stringResource(R.string.common_library), actions.onBack) },
        modifier = modifier.testTag("library_page"),
        // the results take the page: no primary over them, the next step is reading
        bottomBar = { page?.takeIf { it.search !is SearchOutcome.Found }?.let { Bar(it.bar, actions) } },
    ) {
        page?.let { LibraryBody(it, actions, asking, query) }
    }
}

@Composable
private fun Bar(bar: LibraryBar, actions: LibraryActions) {
    val onClick =
        when (bar.kind) {
            LibraryBar.Kind.Get -> actions.onGetEmbedder
            LibraryBar.Kind.Add -> actions.onImport
            LibraryBar.Kind.Rebuild -> actions.onRebuild
        }
    PageActionBar(
        bar.label.resolve(),
        onClick,
        Modifier.testTag("library_bar"),
        blockedBy = bar.blockedBy?.resolve(),
    )
}

@Composable
private fun LibraryBody(page: LibraryPage, actions: LibraryActions, asking: Asking, query: String) {
    page.notice?.let {
        Notice(
            it.text.resolve(),
            Modifier.testTag("library_notice"),
            lead = it.lead?.resolve(),
            onClose = actions.onDismissNotice,
        )
    }
    val search = page.search
    if (search != null) {
        SearchField(
            query,
            actions.onSearch,
            // the whole hint is cut at large text
            stringResource(if (isLargeText()) R.string.library_search else R.string.library_search_documents),
            Modifier.testTag("library_search"),
            loading = search is SearchOutcome.Searching,
        )
        // a failed search leaves the page under it: its card may offer the fix
        if (search is SearchOutcome.Found || search is SearchOutcome.NothingFound) {
            Results(search, actions)
            return
        }
        if (search is SearchOutcome.Failed) {
            Notice(
                listOfNotNull(search.notice.lead?.resolve(), search.notice.text.resolve()).joinToString(" "),
                Modifier.testTag("library_search_failed"),
                action =
                    TextAction(stringResource(R.string.common_try_again), actions.onRetrySearch)
                        .takeIf { search.retryable },
            )
        }
    }
    if (page.empty) {
        PageIntro(stringResource(R.string.library_intro), detail = stringResource(R.string.library_intro_detail))
    } else {
        Section(stringResource(R.string.library_documents), note = page.passages.resolve()) {
            GroupedList(Modifier.testTag("library_documents"), DividerInset.Text) {
                for (item in page.items) row(item.id) { Item(item, asking, actions) }
            }
        }
    }
    Section(stringResource(R.string.common_search_index)) {
        GroupedList(Modifier.testTag("library_embedder"), DividerInset.Text) {
            embedderRows(page.embedder, asking, actions)
        }
        // the page's one note, as far under its card as any other page's: what a rebuild does, or where it is all kept
        val note = (page.embedder as? EmbedderCard.Mismatch)?.note ?: KEPT_ON_PHONE.takeIf { !page.empty }
        note?.let { SectionNote(it.resolve()) }
    }
    if (page.empty) Section(stringResource(R.string.library_how_it_works)) { HowItWorks() }
}

@Composable
private fun Results(search: SearchOutcome, actions: LibraryActions) {
    when (search) {
        is SearchOutcome.Found -> {
            Section(search.label.resolve()) {
                GroupedList(Modifier.testTag("library_results")) {
                    for (hit in search.hits) {
                        row(hit.key) {
                            ListRow(hit.title, subtitle = hit.snippet, onClick = { actions.onOpenHit(hit) })
                        }
                    }
                }
            }
        }

        is SearchOutcome.NothingFound -> {
            Notice(search.text.resolve(), Modifier.testTag("library_nothing"))
        }

        is SearchOutcome.Failed, SearchOutcome.Idle, SearchOutcome.Searching -> {
            Unit
        }
    }
}

private val KEPT_ON_PHONE = uiText(R.string.library_kept_on_phone)

@Composable
private fun HowItWorks() {
    GroupedList(dividerInset = DividerInset.Text) {
        row {
            ListRow(
                stringResource(R.string.library_add_a_file),
                subtitle = stringResource(R.string.library_add_a_file_about, MAX_SIZE.resolve()),
                leading = DemoIcons.Plus,
            )
        }
        row {
            ListRow(
                stringResource(R.string.library_indexed_here),
                subtitle = stringResource(R.string.library_indexed_here_about),
                leading = DemoIcons.Embeddings,
            )
        }
        row {
            ListRow(
                stringResource(R.string.library_ask_in_chat),
                subtitle =
                    stringResource(
                        R.string.library_ask_in_chat_about,
                        stringResource(R.string.common_use_my_library),
                    ),
                leading = DemoIcons.Chats,
            )
        }
    }
}

@Composable
private fun Item(item: LibraryItem, asking: Asking, actions: LibraryActions) {
    val state =
        when (item) {
            is LibraryItem.Document -> {
                DocumentState.Ready(
                    item.detail.resolve(),
                    removal = if (item.removable) removal(item, actions) else null,
                    asking = asking.document == item.id,
                )
            }

            is LibraryItem.Adding -> {
                // no ✕ once its document is being committed: from there it can't be stopped
                val stop = { actions.onCancelImport(item.id) }.takeIf { item.stoppable }
                if (item.waiting) {
                    DocumentState.Waiting(item.detail.resolve(), stop)
                } else {
                    DocumentState.Adding(item.detail.resolve(), item.progress, stop)
                }
            }

            is LibraryItem.Failed -> {
                DocumentState.Failed(
                    item.lead.resolve(),
                    item.reason.resolve(),
                    onDismiss = { actions.onDismissFailure(item.id) },
                )
            }
        }
    DocumentRow(item.title, state, onOpen = { actions.onOpen(item.id) }.takeIf { item is LibraryItem.Document })
}

@Composable
private fun removal(item: LibraryItem.Document, actions: LibraryActions) =
    DocumentRemoval(
        ask = { actions.onAskRemove(item.id) },
        question = stringResource(R.string.library_remove_question, item.title),
        detail = stringResource(R.string.library_remove_document_detail),
        confirm = TextAction(stringResource(R.string.common_remove)) { actions.onRemove(item.id) },
        cancel = { actions.onAskRemove(null) },
    )

private fun GroupScope.embedderRows(card: EmbedderCard, asking: Asking, actions: LibraryActions) {
    row { EmbedderCardRow(card, asking, actions) }
}

@Composable
private fun EmbedderCardRow(card: EmbedderCard, asking: Asking, actions: LibraryActions) {
    when (card) {
        is EmbedderCard.Arriving -> {
            ArrivingRow(card, asking.download && card.stopped, actions)
        }

        is EmbedderCard.Rebuilding -> {
            DocumentRow(card.name, DocumentState.Adding(card.detail.resolve(), card.progress, onCancel = null))
        }

        is EmbedderCard.Ready -> {
            ReadyRow(card, asking.embedder && card.removable, actions)
        }

        is EmbedderCard.Missing -> {
            EmbedderRow(card.name, card.detail.resolve())
        }

        is EmbedderCard.Mismatch -> {
            EmbedderRow(card.name, card.detail.resolve())
        }
    }
}

/** The embedder's download, the same row as in a chat's line (rule 23). */
@Composable
private fun ArrivingRow(card: EmbedderCard.Arriving, asking: Boolean, actions: LibraryActions) {
    EmbedderArrivingRow(
        card.name,
        card.view,
        asking,
        EmbedderRowActions(
            actions.onGetEmbedder,
            actions.onPauseEmbedder,
            actions.onStopEmbedder,
            actions.onAskStopEmbedder,
        ),
    )
}

@Composable
private fun ReadyRow(card: EmbedderCard.Ready, asking: Boolean, actions: LibraryActions) {
    val question =
        RowQuestion(
            stringResource(R.string.library_remove_question, card.name),
            TextAction(stringResource(R.string.common_remove), actions.onRemoveEmbedder),
            onCancel = { actions.onAskRemoveEmbedder(false) },
            detail = stringResource(R.string.library_remove_embedder_detail, card.name),
        )
    val removeLabel = stringResource(R.string.library_remove_named, card.name)
    AskInPlace(question.takeIf { asking }, inset = DividerInset.Text) {
        val bin = @Composable { RowDeleteAction(removeLabel, { actions.onAskRemoveEmbedder(true) }) }
        EmbedderRow(card.name, card.detail.resolve(), control = bin.takeIf { card.removable })
    }
}

@Composable
private fun EmbedderRow(name: String, detail: String, control: (@Composable () -> Unit)? = null) {
    ListRow(name, subtitle = detail, leading = DemoIcons.Embeddings, control = control, wrapSubtitle = true)
}

/** What the embedder's arriving row does, wherever it is drawn: the Library, and the chat's line that started it. */
@Immutable
class EmbedderRowActions(
    val onGet: () -> Unit = {},
    val onPause: () -> Unit = {},
    /** Stops the download and deletes what arrived. */
    val onStop: () -> Unit = {},
    /** Asks (true) or stops asking (false) whether to remove a stopped download. */
    val onAsk: (Boolean) -> Unit = {},
)

/**
 * The embedder's download, as Downloads has every other (rule 23): its ring pauses, resumes or tries again, and its ✕
 * cancels it; one that stopped asks before it is removed, while [asking].
 */
@Composable
internal fun EmbedderArrivingRow(
    name: String,
    line: DownloadLine,
    asking: Boolean,
    actions: EmbedderRowActions,
    modifier: Modifier = Modifier,
) {
    val view = line.view()
    val stopped = view.stage == DownloadStage.Stopped
    val question =
        CancelQuestion(
            Catalog.embedder.key,
            DownloadViews.removing(name, arrived = view.fraction > 0f),
            stopped = true,
        ).asked(actions.onStop, onKeep = { actions.onAsk(false) })
    DownloadRow(
        name,
        view,
        onToggle = if (view.stage == DownloadStage.Downloading) actions.onPause else actions.onGet,
        onCancel = { if (stopped) actions.onAsk(true) else actions.onStop() },
        modifier = modifier,
        question = question.takeIf { asking && stopped },
    )
}
