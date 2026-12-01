package com.suhel.llamabro.demo.ui.library

import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.suhel.llamabro.demo.data.Source
import com.suhel.llamabro.demo.library.EmbedderDoesNotFit
import com.suhel.llamabro.demo.library.LibraryBusy
import com.suhel.llamabro.demo.ui.chat.Markdown
import com.suhel.llamabro.demo.ui.chat.PassageView
import com.suhel.llamabro.demo.ui.chat.Passages
import com.suhel.llamabro.rag.DocumentInfo
import com.suhel.llamabro.rag.IndexMismatch
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.coroutines.CoroutineContext

/**
 * The Library page's state, derived from the library, the embedder's download and fit, and the activity of the imports.
 * Imports and rebuilds run on [background], the app's scope, so leaving the page never stops one halfway; what they are
 * doing and what failed is the repository's ([LibraryControl.activity]), so a page opened meanwhile shows it and can
 * stop it.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class LibraryViewModel(
    private val library: LibraryControl,
    private val embedder: EmbedderControl,
    private val embedderName: String,
    private val embedderBytes: Long,
    private val background: CoroutineScope,
    /** Where a document's text is parsed; a test passes its own dispatcher. */
    private val parsing: CoroutineContext = Dispatchers.Default,
) : ViewModel() {
    private val copy = LibraryCopy(embedderName, embedderBytes)

    private val notice = MutableStateFlow<PageNotice?>(null)

    // the person's input: the document whose text is open, null when none is
    private val opened = MutableStateFlow<String?>(null)

    // the passage of a search result that is open, null when none is
    private val openedHit = MutableStateFlow<Source?>(null)

    private val _query = MutableStateFlow("")

    /** The words in the search field. They are the field's own state, so typing never waits for a search. */
    val query: StateFlow<String> = _query.asStateFlow()

    // bumped by Try again, so the same words are searched again
    private val retries = MutableStateFlow(0)

    private val conditions =
        combine(
            embedder.download,
            embedder.fit.onStart { emit(null) },
            embedder.chatModel,
            embedder.replying,
            embedder.inUse,
            ::Conditions,
        )

    // everything about the library and the embedder that more than one part of the page is built from
    private val snapshots: Flow<Snapshot?> =
        combine(
            conditions,
            library.documents,
            library.mismatch,
            library.activity,
            library.pages,
        ) { c, documents, mismatch, activity, pages ->
            documents?.let { Snapshot(copy.card(c, it.size, mismatch, activity.work), it, activity, pages) }
        }

    private val results: Flow<SearchOutcome> =
        combine(
            _query.debounce { if (it.isBlank()) 0L else SEARCH_DEBOUNCE },
            // searched again when what it searches changes, and not at all while the field is not drawn
            snapshots.map { it?.searched }.distinctUntilChanged(),
            retries,
        ) { words, searched, _ -> words.trim() to searched }
            .flatMapLatest { (words, searched) -> search(words, searched) }

    val page: StateFlow<LibraryPage?> =
        combine(snapshots, notice, results) { snapshot, notice, search ->
            snapshot?.let { copy.page(it, notice, search) }
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT), null)

    /**
     * The document opened from its row, read from the text the library keeps: null when none is open, and once the
     * open one leaves the library.
     */
    val document: StateFlow<DocumentView?> =
        combine(opened, library.documents) { id, documents ->
            documents?.firstOrNull { it.id == id }
        }.distinctUntilChanged()
            .mapLatest { info -> info?.let { view(it) } }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT), null)

    /**
     * The passage a search result opened, at once and then with its document's text around it, if the document is
     * still in the library; null while none is open.
     */
    val passage: StateFlow<PassageView?> =
        openedHit
            .flatMapLatest { source ->
                if (source == null) {
                    flowOf<PassageView?>(null)
                } else {
                    flow {
                        // no reply cites it, so it has no [n]
                        emit(Passages.view(source, null).copy(number = null))
                        emit(Passages.view(source, library.documentText(source.documentId)).copy(number = null))
                    }
                }
            }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT), null)

    /**
     * Adds the picked files, one after another: the library queues them in the order given, so each starts when the
     * one before it has ended, and one that fails leaves the others to go on.
     */
    fun import(uris: List<Uri>) {
        background.launch {
            for (uri in uris) {
                // a name that can't be read doesn't stop the files after it: the file has no better title than this
                val name =
                    try {
                        library.nameOf(uri)
                    } catch (e: CancellationException) {
                        throw e
                    } catch (
                        @Suppress("TooGenericExceptionCaught") _: Exception,
                    ) {
                        uri.lastPathSegment ?: "The file"
                    }
                library.import(uri, name)
            }
        }
    }

    /** Opens document [id]'s text; null closes it. */
    fun open(id: String?) {
        opened.value = id
    }

    fun search(words: String) {
        _query.value = words
    }

    fun retrySearch() = retries.update { it + 1 }

    /** Opens a found passage; null closes it. */
    fun openHit(hit: SearchHit?) {
        openedHit.value = hit?.source
    }

    /** Stops the import of the file with [id], or takes it out of the queue. */
    fun cancelImport(id: String) = library.cancelImport(id)

    fun dismissFailure(id: String) = library.dismissFailure(id)

    fun rebuild() {
        notice.value = null
        background.launch {
            try {
                library.rebuild()
            } catch (e: CancellationException) {
                throw e
            } catch (_: LibraryBusy) {
                notice.value = PageNotice("Couldn't rebuild the index.", "Adding is still under way.")
            } catch (_: EmbedderDoesNotFit) {
                notice.value = PageNotice("Couldn't rebuild the index.", copy.noMemory())
            } catch (
                @Suppress("TooGenericExceptionCaught") _: Exception,
            ) {
                notice.value = PageNotice("Couldn't rebuild the index.", "Nothing was deleted.")
            }
        }
    }

    fun remove(id: String) {
        background.launch {
            try {
                library.remove(id)
                // so the same file, added again under the same id, doesn't open by itself
                opened.compareAndSet(id, null)
            } catch (e: CancellationException) {
                throw e
            } catch (
                @Suppress("TooGenericExceptionCaught") _: Exception,
            ) {
                val title =
                    library.documents
                        .first()
                        ?.firstOrNull { it.id == id }
                        ?.title ?: "the document"
                notice.value = PageNotice("Couldn't remove $title.", "It is still in the library.")
            }
        }
    }

    fun getEmbedder() = embedder.get()

    fun pauseEmbedder() = embedder.pause()

    fun stopEmbedder() {
        background.launch {
            if (!embedder.stop()) {
                notice.value = PageNotice("Couldn't stop getting $embedderName.", "The download is still going.")
            }
        }
    }

    fun removeEmbedder() {
        background.launch {
            if (!embedder.remove()) {
                notice.value =
                    PageNotice("Couldn't remove $embedderName.", "It is still on the phone.")
            }
        }
    }

    fun unloadChatModel() {
        background.launch { embedder.unloadChatModel() }
    }

    fun dismissNotice() {
        notice.value = null
    }

    // parsed off the main thread: a text can be megabytes, so only its start is read and parsed
    private suspend fun view(info: DocumentInfo): DocumentView {
        val text =
            library.documentText(info.id, SHOWN_CHARS + 1)
                ?: return DocumentView(info.title, info.source, null, NOT_KEPT)
        val shown = if (text.length > SHOWN_CHARS) cutForReading(text.take(SHOWN_CHARS)) else text
        val blocks = withContext(parsing) { Markdown.parsePage(shown) }
        val note = "Showing only the start of this document.".takeIf { shown.length < text.length }
        return DocumentView(info.title, info.source, blocks, note)
    }

    // what a search shows: nothing while the field is not drawn, the cause while there is no room, else its hits
    private fun search(words: String, searched: Searched?): Flow<SearchOutcome> =
        when {
            searched == null || words.isEmpty() -> {
                flowOf(SearchOutcome.Idle)
            }

            searched.noRoom != null -> {
                val notice = PageNotice("Couldn't search your documents.", searched.noRoom)
                flowOf(SearchOutcome.Failed(notice, retryable = false))
            }

            else -> {
                runSearch(words)
            }
        }

    private fun runSearch(words: String): Flow<SearchOutcome> =
        flow {
            emit(SearchOutcome.Searching)
            emit(
                try {
                    val hits = library.search(words)
                    if (hits.isEmpty()) {
                        SearchOutcome.NothingFound("Nothing in your documents matches that.")
                    } else {
                        SearchOutcome.Found(count(hits.size, "passage"), hits.map(::searchHit))
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (_: EmbedderDoesNotFit) {
                    // the fit is asked again: when there is still no room its cause replaces this, and when there is
                    // this stands, and trying again is the person's
                    unavailable(copy.noMemory())
                } catch (_: LibraryBusy) {
                    unavailable("The library is being rebuilt.")
                } catch (_: IndexMismatch) {
                    unavailable("Another embedder built the index.")
                } catch (
                    @Suppress("TooGenericExceptionCaught") _: Exception,
                ) {
                    unavailable("Your documents are unchanged.")
                },
            )
        }

    private fun unavailable(text: String) =
        SearchOutcome.Failed(PageNotice("Couldn't search your documents.", text), retryable = true)

    private companion object {
        const val STOP_TIMEOUT = 5_000L
        const val SEARCH_DEBOUNCE = 300L

        // a text this long reads as a page; past it the sheet shows the start, and says so
        const val SHOWN_CHARS = 20_000
        const val NOT_KEPT = "Its text isn't kept. Add the file again to read it here."
    }
}

/** How much of a cut text a line's end or a space must keep to be the place to cut: otherwise the whole is kept. */
private const val CUT_FROM = 0.8

/**
 * [head], a text cut to its cap, cut again so that no word is split: at the last line break when that keeps at least
 * 80% of it, else at the last space when that does, else as it is (a text with no spaces to speak of, like Chinese,
 * keeps its whole cap rather than lose most of it). Never ends with half of a surrogate pair.
 */
internal fun cutForReading(head: String): String {
    val keep = head.length * CUT_FROM
    val line = head.lastIndexOf('\n')
    val space = head.indexOfLast { it.isWhitespace() }
    return when {
        line >= keep -> head.substring(0, line)
        space >= keep -> head.substring(0, space)
        head.isNotEmpty() && head.last().isHighSurrogate() -> head.dropLast(1)
        else -> head
    }
}
