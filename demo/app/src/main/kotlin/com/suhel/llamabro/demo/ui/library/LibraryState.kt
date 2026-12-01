package com.suhel.llamabro.demo.ui.library

import androidx.compose.runtime.Immutable
import com.suhel.llamabro.demo.data.Source
import com.suhel.llamabro.demo.designsystem.patterns.models.DownloadStage
import com.suhel.llamabro.demo.designsystem.patterns.models.DownloadView

/**
 * The Library page (docs/design/demo-app.md §4, the demo), as it draws: the embedder's card, the [items] of the
 * documents area, and the [bar]'s one primary. Every piece of copy is here, so a test says what each state shows.
 */
@Immutable
data class LibraryPage(
    val embedder: EmbedderCard,
    val items: List<LibraryItem>,
    /** The passages of all the documents, the note of the Documents label. */
    val passages: String,
    val bar: LibraryBar,
    /** What went wrong that no row says; dismissed by the person. */
    val notice: PageNotice? = null,
    /** The search field and what it found; null while there is nothing to search, and the field is not drawn. */
    val search: SearchOutcome? = null,
) {
    /** Nothing is listed, queued or failed: the page explains itself instead. */
    val empty: Boolean get() = items.isEmpty()
}

/** The embedder, as its card in "Search index" says it: its [name] over the [detail] line. */
@Immutable
sealed interface EmbedderCard {
    val name: String
    val detail: String

    /**
     * The documents can be searched, or this says why there is no room to. While the fit is checked they can: a search
     * checks it itself.
     */
    val searchable: Boolean get() = this is Ready || this is Checking || this is DoesNotFit

    /** Not on the phone: the bar gets it. */
    data class Missing(override val name: String, override val detail: String) : EmbedderCard

    /** Being got, in any stage, as every screen shows a download. */
    data class Arriving(override val name: String, val view: DownloadView) : EmbedderCard {
        override val detail: String get() = view.detail

        /** It stopped: its ✕ removes it, and asks first. */
        val stopped: Boolean get() = view.stage == DownloadStage.Stopped
    }

    /**
     * On the phone, its fit not read yet, or ([rechecking]) a cause that named a chat model in memory has stopped being
     * true (it was unloaded, or another loaded) and the new answer has not come.
     */
    data class Checking(override val name: String, override val detail: String, val rechecking: Boolean = false) :
        EmbedderCard

    /** On the phone and it loads; [removable] while nothing is using it. */
    data class Ready(override val name: String, override val detail: String, val removable: Boolean) : EmbedderCard

    /** It won't load: the [detail] says the cause and [remedy], when one matches it, offers the fix. */
    data class DoesNotFit(override val name: String, override val detail: String, val remedy: Remedy?) : EmbedderCard

    /** Another embedder built the library: the [detail] says so, the [note] says what the rebuild does. */
    data class Mismatch(override val name: String, override val detail: String, val note: String) : EmbedderCard

    /** Rebuilding the library: a ring at [progress]. */
    data class Rebuilding(override val name: String, override val detail: String, val progress: Float) : EmbedderCard
}

/**
 * The one fix that matches a [EmbedderCard.DoesNotFit] cause. [Kind.Unload] says the chat model is in memory with an
 * [action] ("Unload") that is null while a reply holds it; [Kind.ChangeDefault] is a row that opens Settings.
 */
@Immutable
data class Remedy(val kind: Kind, val title: String, val detail: String, val action: String? = null) {
    enum class Kind { Unload, ChangeDefault }
}

/** A line of the documents area. [id] is stable, so a row keeps its place while its words change. */
@Immutable
sealed interface LibraryItem {
    val id: String
    val title: String

    /** In the library; [removable] unless the library can't take a write now. */
    data class Document(
        override val id: String,
        override val title: String,
        val detail: String,
        val removable: Boolean,
    ) : LibraryItem

    /**
     * Being added ([progress] 0 to 1), or [waiting] behind another; its ✕ stops it while it [stoppable]. [id] is the
     * file's own (its URI).
     */
    data class Adding(
        override val id: String,
        override val title: String,
        val detail: String,
        val progress: Float,
        val waiting: Boolean = false,
        val stoppable: Boolean = true,
    ) : LibraryItem

    /** Not added: the [lead] in the danger ink, then the [reason]; dismissed by the person. */
    data class Failed(override val id: String, override val title: String, val lead: String, val reason: String) :
        LibraryItem
}

/** What the search field has found for the words in it. */
@Immutable
sealed interface SearchOutcome {
    /** Nothing typed: the field alone, over the page. */
    data object Idle : SearchOutcome

    /** Looking: the field's hairline runs. */
    data object Searching : SearchOutcome

    /** The best passages, under [label] ("3 passages"). */
    data class Found(val label: String, val hits: List<SearchHit>) : SearchOutcome

    data class NothingFound(val text: String) : SearchOutcome

    /** The search couldn't run: the [notice] says why; [retryable] when asking again could work. */
    data class Failed(val notice: PageNotice, val retryable: Boolean) : SearchOutcome
}

/** A passage a search found: the document's [title] (with the heading above the passage), a [snippet] of its words. */
@Immutable
data class SearchHit(val key: String, val title: String, val snippet: String, val source: Source)

/** The page's one primary, always the next step; [blockedBy] says why it is off. */
@Immutable
data class LibraryBar(val kind: Kind, val label: String, val blockedBy: String? = null) {
    enum class Kind { Get, Add, Rebuild }
}

/** What went wrong that has no row: a [lead] and the [text] after it. */
@Immutable
data class PageNotice(val lead: String, val text: String)
