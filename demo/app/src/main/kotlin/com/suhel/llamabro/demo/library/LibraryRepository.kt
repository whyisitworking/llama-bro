package com.suhel.llamabro.demo.library

import android.net.Uri
import android.util.Log
import androidx.core.net.toUri
import com.suhel.llamabro.Model
import com.suhel.llamabro.demo.models.Names
import com.suhel.llamabro.demo.text.Untranslated
import com.suhel.llamabro.hub.HfModel
import com.suhel.llamabro.rag.Chunker
import com.suhel.llamabro.rag.Document
import com.suhel.llamabro.rag.DocumentInfo
import com.suhel.llamabro.rag.EmbeddingFormat
import com.suhel.llamabro.rag.Hit
import com.suhel.llamabro.rag.IndexMismatch
import com.suhel.llamabro.rag.IngestProgress
import com.suhel.llamabro.rag.Library
import com.suhel.llamabro.rag.LibraryContents
import com.suhel.llamabro.rag.TokenCounter
import com.suhel.llamabro.rag.search
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerializationException
import okio.ByteString.Companion.encodeUtf8
import okio.FileSystem
import okio.IOException
import okio.Path

/**
 * The library's folder was indexed by [built] (the GGUF's name), and the embedder on the phone, [wanted], can't
 * search it: the page offers a rebuild.
 */
data class Mismatch(val built: String, val wanted: String)

/**
 * The library is being rebuilt, or an import or rebuild is already under way: what needs it fails at once rather than
 * wait minutes for that to end.
 */
class LibraryBusy(what: String) : IllegalStateException(what)

/**
 * The person's library (docs/design/rag.md): documents imported from files, cut and embedded by [embedder] through
 * [embedders], and kept in [dir] (under `noBackupFilesDir`: the vectors are rebuilt from the documents, so a backup
 * needn't carry them). The list is read from the folder without loading the embedder; importing, removing, searching
 * and rebuilding load it. The repository's lock covers only opening and closing the library and a rebuild's claim on
 * the folder, so a search never waits behind an import or a rebuild.
 *
 * A library another embedder built is never changed or deleted behind the person's back: opening it fails with
 * [IndexMismatch], [mismatch] says so, and [rebuild] embeds its passages again with the embedder on the phone.
 *
 * Each imported document's text is also kept in [texts] (beside the library's folder, which a rebuild replaces), so a
 * chat's source can show the passage in its surroundings ([documentText]); it goes when the document is removed, or
 * at a later start of the app when that failed ([deleteLeftoverTexts]).
 *
 * Imports run in [scope], the app's, one at a time ([LibraryWorker]).
 */
class LibraryRepository(
    private val fs: FileSystem,
    private val dir: Path,
    private val embedders: EmbedderHost,
    private val embedder: HfModel,
    scope: CoroutineScope,
    private val read: suspend (Uri, onPage: suspend (PagesRead) -> Unit) -> ReadDocument,
    private val chunker: (Model) -> Chunker = { Chunker(counter = TokenCounter.Model(it)) },
    private val texts: Path? = null,
) {
    // bumped after every write, so the list is read again
    private val changes = MutableStateFlow(0)

    /** What the folder holds and what built it; null with no library yet, or one that can't be read. */
    val contents: Flow<LibraryContents?> =
        changes.map { readContents() }

    /** [Library.contents], or null for a library that can't be read: one the disk refuses, or a damaged manifest. */
    private suspend fun readContents(): LibraryContents? =
        try {
            Library.contents(fs, dir)
        } catch (e: IOException) {
            unreadable(e)
        } catch (e: SerializationException) {
            unreadable(e)
        }

    private fun unreadable(e: Exception): LibraryContents? {
        Log.w("LibraryRepository", "the library can't be read: ${e.javaClass.simpleName}")
        return null
    }

    /** The documents, in the order they were added (a replaced one moves to the end). */
    val documents: Flow<List<DocumentInfo>> = contents.map { it?.documents.orEmpty() }

    /** How many pages each PDF has, by its document's id; the SDK's index has no place for it. */
    val pages: Flow<Map<String, Int>> =
        documents.map { list ->
            withContext(Dispatchers.IO) {
                list.mapNotNull { document -> pagesOf(document.id)?.let { document.id to it } }.toMap()
            }
        }

    // the repository's own source: set when opening the folder fails with IndexMismatch, cleared by a rebuild
    private val _mismatch = MutableStateFlow<Mismatch?>(null)

    /** The folder was built by another embedder; null when it opens, or hasn't been opened yet. */
    val mismatch: StateFlow<Mismatch?> = _mismatch.asStateFlow()

    // covers opening and closing the library and the rebuild's claim on the folder, never a whole import or rebuild
    private val lock = Mutex()

    /** The library open on a loaded embedder; opened again when the host has loaded the embedder again. */
    private var open: OpenLibrary? = null

    private val worker = LibraryWorker(scope) { file, onPage -> addition(file.id.toUri(), onPage) }

    /** The imports and the rebuild: what runs, what waits and what failed. App-wide, so any page can act on it. */
    val activity: StateFlow<LibraryActivity> = worker.activity

    /** Whether a library, with its whole index, is in memory: for the tests. */
    internal val holdsIndex: Boolean get() = open != null

    /** A rebuild owns the folder; under [lock]. */
    private var rebuilding = false

    init {
        // the embedder's idle release gives its memory back to the chat: the index built on it (vectors, BM25 and
        // passages) goes too, and the library opens again on the next use, under its lease
        embedders.onClose { model ->
            lock.withLock {
                if (open?.embedder === model) {
                    open?.library?.close()
                    open = null
                }
            }
        }
    }

    /**
     * Adds the file at [uri] to the queue, unless it is in it already; [name] is the file's own. [activity] says how
     * it goes, and lists it as a failure when it can't be added. A document from the same file is replaced.
     */
    fun import(uri: Uri, name: String) = worker.import(QueuedFile(uri.toString(), name))

    /** Takes the file with [id] (its URI) out of the queue, or stops its import: nothing of it is then committed. */
    fun cancelImport(id: String) = worker.cancel(id)

    /** Takes a failure off the list. */
    fun dismissFailure(id: String) = worker.dismiss(id)

    private fun addition(uri: Uri, onPage: suspend (PagesRead) -> Unit): Flow<IngestProgress> =
        flow {
            leftovers.join()
            val file = read(uri, onPage)
            val document = file.document
            writing { library ->
                emitAll(library.add(document))
                // the document is in: its text is kept whatever happens to this coroutine now
                withContext(NonCancellable) { keepText(document, file.pages) }
            }
        }

    suspend fun remove(id: String) {
        writing {
            it.remove(id)
            deleteText(id)
        }
    }

    /**
     * The text of document [id] as it was imported, the whole of it or its first [limit] characters (of a text that
     * may be megabytes, only that much is read); null when it isn't in the library (removed, or never imported), or was
     * imported before texts were kept.
     */
    suspend fun documentText(id: String, limit: Int? = null): String? {
        val folder = texts ?: return null
        if (documents.first().none { it.id == id }) return null
        return withContext(Dispatchers.IO) {
            val file = folder / textName(id)
            try {
                if (!fs.exists(file)) {
                    null
                } else if (limit == null) {
                    fs.read(file) { readUtf8() }
                } else {
                    // a character is at most four bytes, so this many bytes hold the characters asked for
                    fs.read(file) {
                        val bytes = limit * MAX_BYTES_PER_CHAR
                        request(bytes)
                        readUtf8(minOf(buffer.size, bytes)).take(limit)
                    }
                }
            } catch (e: IOException) {
                Log.w("LibraryRepository", "a document's text can't be read: ${e.javaClass.simpleName}")
                null
            }
        }
    }

    // a text is written and deleted after its document's own commit, when another change to the document may have
    // been committed too: under this lock, each first looks at whether the document is in the library now
    private val textLock = Mutex()

    private suspend fun isIn(id: String): Boolean = documents.first().any { it.id == id }

    // a text that fails to save only loses the passage's surroundings
    private suspend fun keepText(document: Document, pages: Int?) =
        changingTexts("kept") { folder ->
            if (isIn(document.id)) {
                fs.createDirectories(folder)
                val file = folder / textName(document.id)
                val partial = folder / (textName(document.id) + PARTIAL)
                fs.write(partial) { writeUtf8(document.text) }
                fs.atomicMove(partial, file)
                // a replaced PDF's count goes when the file is one no more
                val count = folder / pagesName(document.id)
                if (pages == null) fs.delete(count) else fs.write(count) { writeUtf8(pages.toString()) }
            }
        }

    // a count that can't be read is only not shown
    private fun pagesOf(id: String): Int? {
        val file = texts?.div(pagesName(id)) ?: return null
        return try {
            if (fs.exists(file)) fs.read(file) { readUtf8() }.toIntOrNull() else null
        } catch (e: IOException) {
            Log.w("LibraryRepository", "a document's pages can't be read: ${e.javaClass.simpleName}")
            null
        }
    }

    // the document is out of the library, whether or not its text can be deleted
    private suspend fun deleteText(id: String) =
        changingTexts("deleted") { folder ->
            if (!isIn(id)) {
                fs.delete(folder / textName(id))
                fs.delete(folder / pagesName(id))
            }
        }

    private suspend fun changingTexts(what: String, change: suspend (Path) -> Unit) {
        val folder = texts ?: return
        withContext(Dispatchers.IO) { textLock.withLock { loggingFailure(what) { change(folder) } } }
    }

    private inline fun loggingFailure(what: String, change: () -> Unit) {
        try {
            change()
        } catch (e: IOException) {
            Log.w("LibraryRepository", "a document's text can't be $what: ${e.javaClass.simpleName}")
        }
    }

    // an import and a rebuild wait for it, so it never runs beside either; lazy, so nothing runs while this is made
    private val leftovers = scope.launch(start = CoroutineStart.LAZY) { deleteTextsOfNoDocument() }

    /**
     * Deletes, in the background and once in this process, the texts a removal left behind: one it couldn't delete, or
     * hadn't when the process ended. What can't be deleted now is tried again at the app's next start. The app calls it
     * as it starts; an import or a rebuild waits for it, starting it first when nothing has.
     */
    fun deleteLeftoverTexts() {
        leftovers.start()
    }

    @Untranslated("what the log says failed")
    private suspend fun deleteTextsOfNoDocument() =
        changingTexts("looked up") { folder ->
            // [documents] is also empty for a library that can't be read, whose texts must stay. One that isn't there
            // says nothing either: a rebuild being finished by an open moves the folder away for a moment
            val library = readContents() ?: return@changingTexts
            val kept = library.documents.flatMap { listOf(textName(it.id), pagesName(it.id)) }.toSet()
            for (file in fs.listOrNull(folder).orEmpty()) {
                // each on its own: one that can't be deleted doesn't keep the rest
                if (file.name.removeSuffix(PARTIAL) !in kept) loggingFailure("deleted") { fs.delete(file) }
            }
        }

    private companion object {
        const val MAX_BYTES_PER_CHAR = 4L

        /** Ends the name of a text while it is written. */
        const val PARTIAL = ".tmp"
    }

    // a document id is a short hash of its content URI (TextImport.idOf); a hash of the id names the file
    private fun textName(id: String) = id.encodeUtf8().sha256().hex() + ".txt"

    private fun pagesName(id: String) = id.encodeUtf8().sha256().hex() + ".pages"

    /**
     * Runs [block] with the library open on the embedder, which stays leased until [block] ends: a chat's turn, whose
     * model may search through the SDK's tool (D172) while it writes. The repository's lock is held only to open the
     * library, so an import or a removal can run meanwhile (the library takes one write at a time itself), and a turn
     * never waits for one. During a rebuild it fails at once with [LibraryBusy]; a rebuild that starts later closes
     * the library, and a search after that fails as a closed library does.
     */
    suspend fun <T> leased(block: suspend (Library) -> T): T = withLibrary(block)

    /** The passages that best answer [query] (the library's defaults, F191), as of the last commit. */
    suspend fun search(query: String): List<Hit> = withLibrary { it.search(query) }

    /**
     * Embeds the library again with the embedder on the phone, from the passages it stored (`Library.rebuild`):
     * nothing is deleted, and until it ends the folder holds the old library. It claims the folder while it runs:
     * searches and removals fail at once with [LibraryBusy] rather than wait. [activity] says how it goes.
     * @throws LibraryBusy while an import or another rebuild runs.
     */
    suspend fun rebuild() = worker.rebuild(rebuilt())

    private fun rebuilt(): Flow<IngestProgress> =
        flow {
            leftovers.join()
            embedders.use(embedder) { model ->
                lock.withLock {
                    rebuilding = true
                    // a removal's commit may still be writing: the rebuild rewrites the folder only once it has (D209)
                    open?.library?.closeAndJoin()
                    open = null
                }
                try {
                    emitAll(Library.rebuild(fs, dir, model, EmbeddingFormat.of(model.info), chunker(model)))
                    _mismatch.value = null
                } finally {
                    withContext(NonCancellable) { lock.withLock { rebuilding = false } }
                    changes.update { it + 1 }
                }
            }
        }

    private suspend fun writing(block: suspend (Library) -> Unit) {
        withLibrary { library ->
            try {
                block(library)
            } finally {
                changes.update { it + 1 }
            }
        }
    }

    // the lock covers opening the library, not [block]: the library serializes its own writes, and embedding runs
    // outside them, so a search sees the library as of the last commit and never waits for an import
    private suspend fun <T> withLibrary(block: suspend (Library) -> T): T =
        embedders.use(embedder) { model ->
            val library =
                lock.withLock {
                    // the rebuild owns the folder: opening it now would delete the rebuild's half-written folder
                    if (rebuilding) throw LibraryBusy("the library is being rebuilt")
                    open?.takeIf { it.embedder === model }?.library ?: openOn(model)
                }
            block(library)
        }

    private suspend fun openOn(model: Model): Library {
        // the folder is opened again on another embedder only once the old library's last write has ended (D209)
        open?.library?.closeAndJoin()
        open = null
        val library =
            try {
                Library.open(fs, dir, model, EmbeddingFormat.of(model.info), chunker(model))
            } catch (e: IndexMismatch) {
                _mismatch.value = Mismatch(e.built.modelName, Names.of(embedder))
                throw e
            }
        _mismatch.value = null
        open = OpenLibrary(model, library)
        return library
    }
}

/** The library open on the loaded [embedder] it was opened with. */
private class OpenLibrary(val embedder: Model, val library: Library)
