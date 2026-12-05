package com.suhel.llamabro.demo.ui.chat

import android.net.Uri
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.State
import androidx.compose.runtime.mutableStateOf
import androidx.lifecycle.SavedStateHandle
import com.suhel.llamabro.demo.R
import com.suhel.llamabro.demo.data.db.MessageDocument
import com.suhel.llamabro.demo.designsystem.patterns.chat.DocumentLabel
import com.suhel.llamabro.demo.library.ImportRefused
import com.suhel.llamabro.demo.library.PagesRead
import com.suhel.llamabro.demo.library.ReadFile
import com.suhel.llamabro.demo.text.UiText
import com.suhel.llamabro.demo.text.resolve
import com.suhel.llamabro.demo.text.uiPlural
import com.suhel.llamabro.demo.text.uiText
import com.suhel.llamabro.demo.ui.library.refusal
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** The files a draft's document is read from and kept in; a test fakes them. */
interface DraftFiles {
    suspend fun nameOf(uri: Uri): String

    suspend fun read(uri: Uri, onPage: suspend (PagesRead) -> Unit): ReadFile

    /** Stages a document's text and returns its name. */
    suspend fun save(text: String): String

    /** Deletes a staged text; one already sent is no longer staged, and stays. */
    suspend fun discard(file: String)

    fun exists(file: String): Boolean
}

/** The document in the message bar: what its chip says, and the document once it is read (null while it is). */
@Immutable
data class DraftDocument(val label: DocumentLine, val document: MessageDocument? = null)

/** A document's chip, with its [detail] in the app's words, which [view] says in the phone's language (D264). */
@Immutable
data class DocumentLine(val name: String, val detail: UiText? = null)

/** The design system's chip for this line, in the phone's language. */
@Composable
@ReadOnlyComposable
fun DocumentLine.view(): DocumentLabel = DocumentLabel(name, detail?.resolve())

/** A document as its chip says it: "Lease agreement.pdf · 12 pages"; text and Markdown are their name alone. */
internal fun labelOf(document: MessageDocument) =
    DocumentLine(document.name, document.pages?.let { uiPlural(R.plurals.chat_pages, it) })

/** "Reading page 3 of 12" while a PDF is read; "Reading" before its first page. */
private fun readingPage(pages: PagesRead) = uiText(R.string.chat_reading_page, pages.done, pages.of)

/**
 * The message bar's one document: read in [scope], the screen's, staged, then taken by a send. It follows the draft's
 * pictures: from the moment a send [carry]s it until it [ended], nothing that empties the bar deletes it, and a staged
 * text nobody holds is deleted in [background], the app's scope. A document still being read is only in memory.
 */
class DocumentDraft(
    private val files: DraftFiles,
    private val savedState: SavedStateHandle,
    private val scope: CoroutineScope,
    private val background: CoroutineScope,
    private val problem: ProblemLine,
    /** The bar's document was taken away or replaced: what was said of it is said no more. */
    private val onChanged: () -> Unit,
) {
    // a read's end, a send's and the person's actions come on different threads: each change is made under it
    private val lock = Any()

    // user input: the document picked, until it is sent or taken away
    private val _shown = mutableStateOf<DraftDocument?>(null)
    val shown: State<DraftDocument?> = _shown

    /** It is still being read. */
    val reading: Boolean get() = _shown.value?.let { it.document == null } == true

    private var read: Job? = null
    private var carried: MessageDocument? = null
    private var closed = false

    init {
        val file = savedState.get<String>(FILE_KEY)
        if (file != null && files.exists(file)) {
            val name = savedState.get<String>(NAME_KEY).orEmpty()
            val document = MessageDocument(file, name, savedState.get<Int>(PAGES_KEY))
            _shown.value = DraftDocument(labelOf(document), document)
        } else if (file != null) {
            save(null)
            problem.show(uiText(R.string.chat_document_gone))
        }
    }

    /** Reads the file at [uri] into the bar, in place of a document already there. */
    fun attach(uri: Uri) {
        lateinit var job: Job
        job =
            scope.launch(start = CoroutineStart.LAZY) {
                try {
                    val name = files.nameOf(uri)
                    update(job) { DraftDocument(DocumentLine(name, uiText(R.string.common_reading))) }
                    val file =
                        files.read(uri) { pages ->
                            update(job) { DraftDocument(DocumentLine(name, readingPage(pages))) }
                        }
                    // a text once staged is always either the bar's or deleted, whatever is cancelled meanwhile
                    withContext(NonCancellable) { keep(job, file) }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: ImportRefused) {
                    fail(job, e.reason)
                } catch (
                    @Suppress("TooGenericExceptionCaught") ignored: Exception,
                ) {
                    // anything else that stops the import is an unreadable file
                    fail(job, ImportRefused.Reason.Unreadable)
                }
            }
        val replaced =
            synchronized(lock) {
                if (closed) return
                take().also { read = job }
            }
        onChanged()
        delete(replaced)
        job.start()
    }

    private suspend fun keep(job: Job, file: ReadFile) {
        val document = MessageDocument(files.save(file.text), file.name, file.pages)
        val kept =
            update(job) {
                read = null
                save(document)
                DraftDocument(labelOf(document), document)
            }
        if (kept) problem.clear() else files.discard(document.file)
    }

    private fun fail(job: Job, reason: ImportRefused.Reason) {
        val mine =
            update(job) {
                read = null
                null
            }
        if (mine) problem.show(uiText(R.string.chat_document_not_added, refusal(reason)))
    }

    /** Shows what [change] gives if [job]'s is still the bar's read; false when it was taken away or replaced. */
    private fun update(job: Job, change: () -> DraftDocument?): Boolean =
        synchronized(lock) {
            if (read !== job || closed) return false
            _shown.value = change()
            true
        }

    /** Takes the document out of the bar. */
    fun remove() {
        val taken = synchronized(lock) { take() }
        onChanged()
        delete(taken)
    }

    /** The document a send takes, which is then the send's until it [ended]. */
    fun carry(): MessageDocument? = synchronized(lock) { _shown.value?.document.also { carried = it } }

    /** The send that [carry]d the document ended; [sent] when its message has it now. */
    fun ended(sent: Boolean) {
        val left =
            synchronized(lock) {
                val document = carried
                carried = null
                val inBar = document != null && _shown.value?.document == document
                if (sent && inBar) {
                    _shown.value = null
                    save(null)
                }
                document?.takeIf { !sent && (closed || !inBar) }
            }
        delete(left)
    }

    /** The bar is gone: its document goes too, unless a send under way has it. */
    fun close() =
        delete(
            synchronized(lock) {
                closed = true
                read?.cancel()
                _shown.value?.document?.takeIf { it != carried }
            },
        )

    // under the lock: empties the bar, and answers with what nobody holds then
    private fun take(): MessageDocument? {
        val document = _shown.value?.document
        read?.cancel()
        read = null
        _shown.value = null
        save(null)
        return document?.takeIf { it != carried }
    }

    private fun delete(document: MessageDocument?) {
        if (document != null) background.launch { files.discard(document.file) }
    }

    private fun save(document: MessageDocument?) {
        savedState[FILE_KEY] = document?.file
        savedState[NAME_KEY] = document?.name
        savedState[PAGES_KEY] = document?.pages
    }

    private companion object {
        const val FILE_KEY = "draft.document"
        const val NAME_KEY = "draft.document.name"
        const val PAGES_KEY = "draft.document.pages"
    }
}
