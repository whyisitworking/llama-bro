package com.suhel.llamabro.demo.ui.library

import com.suhel.llamabro.demo.R
import com.suhel.llamabro.demo.data.Source
import com.suhel.llamabro.demo.library.ImportFailure
import com.suhel.llamabro.demo.library.ImportRefused
import com.suhel.llamabro.demo.library.LibraryActivity
import com.suhel.llamabro.demo.library.LibraryWork
import com.suhel.llamabro.demo.library.Mismatch
import com.suhel.llamabro.demo.library.PagesRead
import com.suhel.llamabro.demo.library.TextImport
import com.suhel.llamabro.demo.models.Format
import com.suhel.llamabro.demo.text.DOT
import com.suhel.llamabro.demo.text.UiText
import com.suhel.llamabro.demo.text.asUiText
import com.suhel.llamabro.demo.text.uiPlural
import com.suhel.llamabro.demo.text.uiText
import com.suhel.llamabro.rag.DocumentInfo
import com.suhel.llamabro.rag.Hit
import com.suhel.llamabro.rag.IngestProgress

/** What decides the embedder's card, besides the library: its download, and whether something uses it. */
internal class Conditions(val download: EmbedderDownload, val inUse: Boolean)

/** What the page is built from: the embedder's card, the documents, and what the imports are doing. */
internal data class Snapshot(
    val card: EmbedderCard,
    val documents: List<DocumentInfo>,
    val activity: LibraryActivity,
    /** How many pages each PDF has, by its document's id. */
    val pages: Map<String, Int> = emptyMap(),
) {
    /** What a search runs over; null while there is nothing to search, and the field is not drawn. */
    val searched: List<DocumentInfo>? = documents.takeIf { it.isNotEmpty() && card is EmbedderCard.Ready }
}

/**
 * Every word of the Library page and the shape it is drawn from: the state table of docs/design/demo-app.md §4 as
 * functions of what the library and the embedder are doing. Pure, so the view model's tests say what each state shows.
 */
internal class LibraryCopy(private val embedderName: String, private val embedderBytes: Long) {
    fun page(snapshot: Snapshot, notice: PageNotice?, search: SearchOutcome): LibraryPage {
        val (card, documents, activity) = snapshot
        val work = activity.work
        // a write needs the embedder on hand and the folder whole: a rebuild owns it, another embedder's can't open
        val removable = card is EmbedderCard.Ready
        val items =
            documents.map { document(it, removable, snapshot.pages[it.id]) } +
                listOfNotNull((work as? LibraryWork.Import)?.let(::adding)) +
                activity.waiting.map {
                    LibraryItem.Adding(it.id, title(it.name), uiText(R.string.library_waiting), 0f, waiting = true)
                } +
                activity.failures.map {
                    LibraryItem.Failed(it.id, it.name, uiText(R.string.library_not_added), reason(it.reason))
                }
        return LibraryPage(
            card,
            items,
            passageCount(documents.sumOf { it.chunks }),
            bar(card),
            notice,
            search.takeIf { snapshot.searched != null },
        )
    }

    fun card(c: Conditions, documents: Int, mismatch: Mismatch?, work: LibraryWork?): EmbedderCard {
        val size = Format.sizeText(embedderBytes)
        val download = c.download
        return when {
            download == EmbedderDownload.Absent -> {
                EmbedderCard.Missing(embedderName, Format.dottedText(uiText(R.string.library_needed_to_index), size))
            }

            download is EmbedderDownload.Arriving -> {
                EmbedderCard.Arriving(embedderName, download.view)
            }

            work is LibraryWork.Rebuild -> {
                val (detail, progress) = passages(uiText(R.string.library_rebuilding), work.step)
                EmbedderCard.Rebuilding(embedderName, detail, progress)
            }

            mismatch != null -> {
                EmbedderCard.Mismatch(
                    embedderName,
                    uiText(R.string.library_built_by_another),
                    uiPlural(R.plurals.library_rebuild_note, documents, documents, embedderName),
                )
            }

            // only what nothing holds can go: an import, a rebuild, a search or a chat's turn holds it
            else -> {
                EmbedderCard.Ready(
                    embedderName,
                    Format.dottedText(uiText(R.string.common_on_this_phone), size),
                    removable = work == null && !c.inUse,
                )
            }
        }
    }

    private fun bar(card: EmbedderCard): LibraryBar =
        when (card) {
            is EmbedderCard.Missing -> {
                val named = Format.dottedText(embedderName.asUiText(), Format.sizeText(embedderBytes))
                LibraryBar(LibraryBar.Kind.Get, uiText(R.string.common_download_named, named))
            }

            is EmbedderCard.Arriving -> {
                LibraryBar(LibraryBar.Kind.Add, ADD, uiText(R.string.library_add_once_embedder_here, embedderName))
            }

            is EmbedderCard.Mismatch -> {
                LibraryBar(LibraryBar.Kind.Rebuild, uiText(R.string.library_rebuild_the_index))
            }

            is EmbedderCard.Rebuilding -> {
                LibraryBar(LibraryBar.Kind.Add, ADD, uiText(R.string.library_add_once_rebuilt))
            }

            // adding stays on while one is added: more files wait their turn
            is EmbedderCard.Ready -> {
                LibraryBar(LibraryBar.Kind.Add, ADD)
            }
        }

    private fun adding(work: LibraryWork.Import): LibraryItem.Adding {
        val (detail, progress) =
            when (val step = work.step) {
                null -> reading(work.reading)
                IngestProgress.Saved -> uiText(R.string.library_saving) to 1f
                else -> passages(uiText(R.string.library_indexing), step)
            }
        return LibraryItem.Adding(
            work.file.id,
            title(work.file.name),
            // a stop that was accepted is on its way: the row says so and has no ✕ to press again
            if (work.stop == LibraryWork.Import.Stop.Asked) uiText(R.string.library_stopping) else detail,
            progress,
            stoppable = work.stop == LibraryWork.Import.Stop.Possible,
        )
    }

    // fixed sentences: no exception's text reaches the screen

    private fun reason(reason: ImportFailure.Reason): UiText =
        when (reason) {
            ImportFailure.Reason.Unsupported -> refusal(ImportRefused.Reason.Unsupported)
            ImportFailure.Reason.TooLarge -> refusal(ImportRefused.Reason.TooLarge)
            ImportFailure.Reason.NoText -> refusal(ImportRefused.Reason.NoText)
            ImportFailure.Reason.Unreadable -> refusal(ImportRefused.Reason.Unreadable)
            ImportFailure.Reason.PdfTooLarge -> refusal(ImportRefused.Reason.PdfTooLarge)
            ImportFailure.Reason.PdfNoText -> refusal(ImportRefused.Reason.PdfNoText)
            ImportFailure.Reason.PdfProtected -> refusal(ImportRefused.Reason.PdfProtected)
            ImportFailure.Reason.NoPdfReader -> refusal(ImportRefused.Reason.NoPdfReader)
            ImportFailure.Reason.RebuildRunning -> uiText(R.string.common_library_rebuilding)
            ImportFailure.Reason.NeedsRebuild -> uiText(R.string.library_rebuild_first)
            ImportFailure.Reason.Other -> uiText(R.string.library_failed_indexing)
        }
}

/** Why a picked file was refused, in the Library and in a chat. */
internal fun refusal(reason: ImportRefused.Reason): UiText =
    when (reason) {
        ImportRefused.Reason.Unsupported -> uiText(R.string.library_refused_unsupported)
        ImportRefused.Reason.TooLarge -> uiText(R.string.library_refused_too_large, MAX_SIZE)
        ImportRefused.Reason.NoText -> uiText(R.string.library_refused_no_text)
        ImportRefused.Reason.Unreadable -> uiText(R.string.library_refused_unreadable)
        ImportRefused.Reason.PdfTooLarge -> uiText(R.string.library_refused_pdf_too_large, MAX_SIZE)
        ImportRefused.Reason.PdfNoText -> uiText(R.string.library_refused_pdf_no_text)
        ImportRefused.Reason.PdfProtected -> uiText(R.string.library_refused_pdf_protected)
        ImportRefused.Reason.NoPdfReader -> uiText(R.string.library_refused_no_pdf_reader)
    }

private val ADD = uiText(R.string.library_add_a_document)
private const val SNIPPET_LINES = 2

/** The largest file the library takes: "8 MB". */
internal val MAX_SIZE: UiText = uiText(R.string.format_mb, TextImport.MAX_BYTES / TextImport.BYTES_PER_MIB)

// "Reading page 3 of 12" and its ring, for a PDF; any other file is read at once
internal fun reading(pages: PagesRead?): Pair<UiText, Float> =
    if (pages == null) {
        uiText(R.string.library_reading) to 0f
    } else {
        uiText(R.string.library_reading_page, pages.done, pages.of) to pages.done.toFloat() / pages.of
    }

// "Indexing · 16 of 40 passages" and its ring; a step that isn't counting yet is the bare verb
internal fun passages(verb: UiText, step: IngestProgress?): Pair<UiText, Float> =
    when (step) {
        is IngestProgress.Chunked -> counted(verb, 0, step.chunks)
        is IngestProgress.Embedded -> counted(verb, step.done, step.of)
        IngestProgress.Saved, null -> verb to 0f
    }

private fun counted(verb: UiText, done: Int, of: Int) =
    Format.dottedText(verb, uiPlural(R.plurals.library_passages_of, of, done, of)) to
        if (of > 0) done.toFloat() / of else 0f

// the document's title, with the heading the passage sits under; its first two lines
internal fun searchHit(hit: Hit) =
    SearchHit(
        "${hit.documentId}:${hit.start}",
        listOfNotNull(hit.title, hit.headings.lastOrNull()).filter(String::isNotBlank).joinToString(DOT),
        hit.text
            .lineSequence()
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .take(SNIPPET_LINES)
            .joinToString("\n"),
        Source(hit.rank, hit.documentId, hit.title, hit.start, hit.end, hit.headings, hit.text),
    )

internal fun document(info: DocumentInfo, removable: Boolean, pages: Int? = null) =
    LibraryItem.Document(
        info.id,
        info.title,
        Format.dottedText(
            kind(info.source),
            pages?.let { uiPlural(R.plurals.library_pages, it) },
            passageCount(info.chunks),
        ),
        removable,
    )

// by the extension the file came with; a source that says nothing of its type names none
private fun kind(source: String?): UiText? =
    when (source?.substringAfterLast('.', "")?.lowercase()) {
        "md", "markdown" -> R.string.library_kind_markdown
        "txt", "text" -> R.string.library_kind_text
        "pdf" -> R.string.library_kind_pdf
        else -> null
    }?.let(::uiText)

// an adding row names the file without its extension, as the document it will be does
internal fun title(name: String) = name.substringBeforeLast('.').ifBlank { name }

/** "1 passage", "142 passages". */
internal fun passageCount(n: Int): UiText = uiPlural(R.plurals.library_passages, n)
