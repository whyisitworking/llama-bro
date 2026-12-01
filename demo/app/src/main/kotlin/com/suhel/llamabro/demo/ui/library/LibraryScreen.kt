package com.suhel.llamabro.demo.ui.library

import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.suhel.llamabro.demo.designsystem.components.ConfirmInPlace
import com.suhel.llamabro.demo.designsystem.components.DemoIcons
import com.suhel.llamabro.demo.designsystem.components.DividerInset
import com.suhel.llamabro.demo.designsystem.components.GroupScope
import com.suhel.llamabro.demo.designsystem.components.GroupedList
import com.suhel.llamabro.demo.designsystem.components.ListRow
import com.suhel.llamabro.demo.designsystem.components.Notice
import com.suhel.llamabro.demo.designsystem.components.PageIntro
import com.suhel.llamabro.demo.designsystem.components.QuietButtonStyle
import com.suhel.llamabro.demo.designsystem.components.RowAction
import com.suhel.llamabro.demo.designsystem.components.SearchField
import com.suhel.llamabro.demo.designsystem.components.SectionLabel
import com.suhel.llamabro.demo.designsystem.components.SectionNote
import com.suhel.llamabro.demo.designsystem.components.TextAction
import com.suhel.llamabro.demo.designsystem.components.TopBar
import com.suhel.llamabro.demo.designsystem.foundation.DemoSpacing
import com.suhel.llamabro.demo.designsystem.layout.PageActionBar
import com.suhel.llamabro.demo.designsystem.layout.Screen
import com.suhel.llamabro.demo.designsystem.layout.Stack
import com.suhel.llamabro.demo.designsystem.layout.isLargeText
import com.suhel.llamabro.demo.designsystem.patterns.library.DocumentRemoval
import com.suhel.llamabro.demo.designsystem.patterns.library.DocumentRow
import com.suhel.llamabro.demo.designsystem.patterns.library.DocumentState
import com.suhel.llamabro.demo.library.TextImport
import com.suhel.llamabro.demo.ui.Screens
import com.suhel.llamabro.demo.ui.chat.PassageSheet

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
    val onStopEmbedder: () -> Unit = {},
    val onUnload: () -> Unit = {},
    /** Asks the search to run again. */
    val onRetrySearch: () -> Unit = {},
    /** Opens Settings › Default model. */
    val onChangeDefault: () -> Unit = {},
    val onDismissNotice: () -> Unit = {},
    val onBack: (() -> Unit)? = null,
)

/** The questions the page is asking now: which document, or the embedder, is about to be removed. */
data class Asking(val document: String? = null, val embedder: Boolean = false)

/**
 * The Library page, stateful (docs/design/demo-app.md §4): the library through its view model, the system's file
 * picker and the questions Remove asks, kept across rotation. [onBack] is null where the page is a tab;
 * [onChangeDefault] opens Settings › Default model.
 */
@Composable
fun LibraryScreen(screens: Screens, onBack: (() -> Unit)?, onChangeDefault: () -> Unit) {
    val vm = viewModel(key = "library") { screens.libraryViewModel() }
    val page by vm.page.collectAsStateWithLifecycle()
    val picker =
        rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments(), vm::import)
    var document by rememberSaveable { mutableStateOf<String?>(null) }
    var embedder by rememberSaveable { mutableStateOf(false) }
    // a question is answered or withdrawn: Back withdraws it before it leaves the page
    BackHandler(enabled = document != null || embedder) {
        document = null
        embedder = false
    }
    val actions =
        remember(vm, picker, onBack, onChangeDefault) {
            LibraryActions(
                onImport = { picker.launch(TextImport.PICKER_TYPES) },
                onAskRemove = { document = it },
                onRemove = {
                    document = null
                    vm.remove(it)
                },
                onAskRemoveEmbedder = { embedder = it },
                onRemoveEmbedder = {
                    embedder = false
                    vm.removeEmbedder()
                },
                onOpen = vm::open,
                onSearch = vm::search,
                onOpenHit = vm::openHit,
                onCancelImport = vm::cancelImport,
                onDismissFailure = vm::dismissFailure,
                onRebuild = vm::rebuild,
                onGetEmbedder = vm::getEmbedder,
                onStopEmbedder = vm::stopEmbedder,
                onUnload = vm::unloadChatModel,
                onRetrySearch = vm::retrySearch,
                onChangeDefault = onChangeDefault,
                onDismissNotice = vm::dismissNotice,
                onBack = onBack,
            )
        }
    // a document that goes (removed on another page, say) takes its question with it
    val asking = Asking(document?.takeIf { id -> page?.items?.any { it.id == id } == true }, embedder)
    val query by vm.query.collectAsStateWithLifecycle()
    LibraryContent(page, actions, asking = asking, query = query)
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
        topBar = { TopBar("Library", actions.onBack) },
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
    PageActionBar(bar.label, onClick, Modifier.testTag("library_bar"), blockedBy = bar.blockedBy)
}

@Composable
private fun LibraryBody(page: LibraryPage, actions: LibraryActions, asking: Asking, query: String) {
    page.notice?.let {
        Notice(it.text, Modifier.testTag("library_notice"), TextAction("OK", actions.onDismissNotice), lead = it.lead)
    }
    val search = page.search
    if (search != null) {
        SearchField(
            query,
            actions.onSearch,
            // the whole hint is cut at large text
            if (isLargeText()) "Search" else "Search your documents",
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
                search.notice.text,
                Modifier.testTag("library_search_failed"),
                action = TextAction("Try again", actions.onRetrySearch).takeIf { search.retryable },
                lead = search.notice.lead,
            )
        }
    }
    if (page.empty) {
        PageIntro("Your documents, searchable on this phone.", detail = INTRO)
    } else {
        Group("Documents", note = page.passages) {
            GroupedList(Modifier.testTag("library_documents"), DividerInset.Text) {
                for (item in page.items) row(item.id) { Item(item, asking, actions) }
            }
        }
    }
    Group("Search index") {
        GroupedList(Modifier.testTag("library_embedder"), DividerInset.Text) {
            embedderRows(page.embedder, asking, actions)
        }
        // the page's one note, as far under its card as any other page's: what a rebuild does, or where it is all kept
        val note = (page.embedder as? EmbedderCard.Mismatch)?.note ?: KEPT_ON_PHONE.takeIf { !page.empty }
        note?.let { SectionNote(it, Modifier.padding(top = DemoSpacing.inline)) }
    }
    if (page.empty) Group("How it works") { HowItWorks() }
}

@Composable
private fun Results(search: SearchOutcome, actions: LibraryActions) {
    when (search) {
        is SearchOutcome.Found -> {
            Group(search.label) {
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
            Notice(search.text, Modifier.testTag("library_nothing"))
        }

        is SearchOutcome.Failed, SearchOutcome.Idle, SearchOutcome.Searching -> {
            Unit
        }
    }
}

private const val INTRO =
    "Add PDF, text and Markdown files, then ask about them in a chat. They're indexed here, and nothing leaves " +
        "the phone."
private const val KEPT_ON_PHONE = "Documents and their index stay on this phone and aren't backed up."

/** A label over its card, as every group of the page is. */
@Composable
private fun Group(label: String, note: String? = null, content: @Composable () -> Unit) {
    Stack(DemoSpacing.inline) {
        SectionLabel(label, note = note)
        content()
    }
}

@Composable
private fun HowItWorks() {
    GroupedList(dividerInset = DividerInset.Text) {
        row {
            ListRow(
                "Add a file",
                subtitle = "PDF, text or Markdown, up to ${TextImport.MAX_BYTES / TextImport.BYTES_PER_MIB}\u00A0MB",
                leading = DemoIcons.Plus,
            )
        }
        row {
            ListRow(
                "Indexed on this phone",
                subtitle = "Cut into passages, searchable by meaning",
                leading = DemoIcons.Embeddings,
            )
        }
        row {
            ListRow("Ask about it in a chat", subtitle = "Tap + and turn on Use my library", leading = DemoIcons.Chats)
        }
    }
}

@Composable
private fun Item(item: LibraryItem, asking: Asking, actions: LibraryActions) {
    val state =
        when (item) {
            is LibraryItem.Document -> {
                DocumentState.Ready(
                    item.detail,
                    removal = if (item.removable) removal(item, actions) else null,
                    asking = asking.document == item.id,
                )
            }

            is LibraryItem.Adding -> {
                // no ✕ once its document is being committed: from there it can't be stopped
                val stop = { actions.onCancelImport(item.id) }.takeIf { item.stoppable }
                if (item.waiting) {
                    DocumentState.Waiting(item.detail, stop)
                } else {
                    DocumentState.Adding(item.detail, item.progress, stop)
                }
            }

            is LibraryItem.Failed -> {
                DocumentState.Failed(item.lead, item.reason, onDismiss = { actions.onDismissFailure(item.id) })
            }
        }
    DocumentRow(item.title, state, onOpen = { actions.onOpen(item.id) }.takeIf { item is LibraryItem.Document })
}

private fun removal(item: LibraryItem.Document, actions: LibraryActions) =
    DocumentRemoval(
        ask = { actions.onAskRemove(item.id) },
        question = "Remove ${item.title}?",
        detail = "Its passages leave the library. Your file stays where it is.",
        confirm = TextAction("Remove") { actions.onRemove(item.id) },
        cancel = { actions.onAskRemove(null) },
    )

private fun GroupScope.embedderRows(card: EmbedderCard, asking: Asking, actions: LibraryActions) {
    row { EmbedderCardRow(card, asking, actions) }
    val remedy = (card as? EmbedderCard.DoesNotFit)?.remedy
    if (remedy != null) row { RemedyRow(remedy, actions) }
}

@Composable
private fun EmbedderCardRow(card: EmbedderCard, asking: Asking, actions: LibraryActions) {
    when (card) {
        is EmbedderCard.Getting -> {
            val stop = "Stop getting ${card.name}"
            DocumentRow(
                card.name,
                DocumentState.Adding(card.detail, card.progress, actions.onStopEmbedder, cancelLabel = stop),
            )
        }

        is EmbedderCard.Rebuilding -> {
            DocumentRow(card.name, DocumentState.Adding(card.detail, card.progress, onCancel = null))
        }

        is EmbedderCard.Stalled -> {
            val restart = TextAction(card.action, actions.onGetEmbedder)
            DocumentRow(card.name, DocumentState.Stalled(card.detail, card.progress, restart))
        }

        is EmbedderCard.Ready -> {
            ReadyRow(card, asking.embedder && card.removable, actions)
        }

        is EmbedderCard.Missing, is EmbedderCard.Checking, is EmbedderCard.DoesNotFit, is EmbedderCard.Mismatch -> {
            EmbedderRow(card)
        }
    }
}

// Remove is a text action on the one embedder model, and asks in place
@Composable
private fun ReadyRow(card: EmbedderCard.Ready, asking: Boolean, actions: LibraryActions) {
    ConfirmInPlace(
        asking = asking,
        question = "Remove ${card.name}?",
        confirm = TextAction("Remove", actions.onRemoveEmbedder),
        onCancel = { actions.onAskRemoveEmbedder(false) },
        detail = "Your documents stay, but you can't search or add to them until you get ${card.name} again.",
        questionInset = DemoSpacing.textStart,
    ) {
        val remove = TextAction("Remove") { actions.onAskRemoveEmbedder(true) }
        EmbedderRow(
            card,
            end = if (card.removable) ({ RowAction(remove, style = QuietButtonStyle.Danger) }) else null,
        )
    }
}

@Composable
private fun RemedyRow(remedy: Remedy, actions: LibraryActions) {
    when (remedy.kind) {
        // the chat model's state, and a text action that frees it
        Remedy.Kind.Unload -> {
            ListRow(
                remedy.title,
                subtitle = remedy.detail,
                leading = DemoIcons.Chats,
                end = remedy.action?.let { label -> { RowAction(TextAction(label, actions.onUnload)) } },
                wrapSubtitle = true,
            )
        }

        Remedy.Kind.ChangeDefault -> {
            ListRow(
                remedy.title,
                subtitle = remedy.detail,
                leading = DemoIcons.Settings,
                onClick = actions.onChangeDefault,
                chevron = true,
                wrapSubtitle = true,
            )
        }
    }
}

@Composable
private fun EmbedderRow(card: EmbedderCard, end: (@Composable () -> Unit)? = null) {
    ListRow(card.name, subtitle = card.detail, leading = DemoIcons.Embeddings, end = end, wrapSubtitle = true)
}
