package com.suhel.llamabro.demo.ui.library

import com.suhel.llamabro.demo.data.Source
import com.suhel.llamabro.demo.designsystem.patterns.models.DownloadStage
import com.suhel.llamabro.demo.designsystem.patterns.models.DownloadView
import com.suhel.llamabro.demo.library.EmbedderFit
import com.suhel.llamabro.demo.library.ImportFailure
import com.suhel.llamabro.demo.library.ImportRefused
import com.suhel.llamabro.demo.library.LibraryActivity
import com.suhel.llamabro.demo.library.LibraryWork
import com.suhel.llamabro.demo.library.Mismatch
import com.suhel.llamabro.demo.library.PagesRead
import com.suhel.llamabro.demo.library.TextImport
import com.suhel.llamabro.demo.models.Format
import com.suhel.llamabro.rag.DocumentInfo
import com.suhel.llamabro.rag.Hit
import com.suhel.llamabro.rag.IngestProgress

/**
 * What decides the embedder's card, besides the library: its download, its fit, the chat model in memory, a reply under
 * way, and its use.
 */
internal class Conditions(
    val download: EmbedderDownload,
    val fit: EmbedderFit?,
    val chat: String?,
    val replying: Boolean,
    val inUse: Boolean,
) {
    /**
     * The fit names a chat model as the one in memory and that model is not: the cause has gone stale, since the
     * answer that said it was given before it was unloaded (or another model loaded), and a new answer is on its way.
     */
    val stale: Boolean get() = fit is EmbedderFit.DoesNotFit && fit.besideLoaded && fit.beside != chat
}

/** What the page is built from: the embedder's card, the documents, and what the imports are doing. */
internal data class Snapshot(
    val card: EmbedderCard,
    val documents: List<DocumentInfo>,
    val activity: LibraryActivity,
    /** How many pages each PDF has, by its document's id. */
    val pages: Map<String, Int> = emptyMap(),
) {
    /** What a search runs over; null while there is nothing to search, and the field is not drawn. */
    val searched: Searched? =
        if (documents.isEmpty() || !card.searchable) {
            null
        } else {
            Searched(documents, (card as? EmbedderCard.DoesNotFit)?.detail)
        }
}

/**
 * All that a search depends on besides its words: the [documents], and the cause when there is [noRoom] for the
 * embedder. Never whether the embedder can be removed, which a search changes by holding it.
 */
internal data class Searched(val documents: List<DocumentInfo>, val noRoom: String?)

/**
 * Every word of the Library page and the shape it is drawn from: the state table of docs/design/demo-app.md §4 as
 * functions of what the library and the embedder are doing. Pure, so the view model's tests say what each state shows.
 */
internal class LibraryCopy(private val embedderName: String, private val embedderBytes: Long) {
    fun page(snapshot: Snapshot, notice: PageNotice?, search: SearchOutcome): LibraryPage {
        val (card, documents, activity) = snapshot
        val work = activity.work
        // a write needs the embedder on hand and the folder whole: a rebuild owns it, another embedder's can't open
        val removable = card is EmbedderCard.Ready || card is EmbedderCard.Checking
        val items =
            documents.map { document(it, removable, snapshot.pages[it.id]) } +
                listOfNotNull((work as? LibraryWork.Import)?.let(::adding)) +
                activity.waiting.map {
                    LibraryItem.Adding(it.id, title(it.name), "Waiting", 0f, waiting = true)
                } +
                activity.failures.map { LibraryItem.Failed(it.id, it.name, FAILED_LEAD, reason(it.reason)) }
        return LibraryPage(
            card,
            items,
            count(documents.sumOf { it.chunks }, "passage"),
            bar(card),
            notice,
            search.takeIf { snapshot.searched != null },
        )
    }

    fun card(c: Conditions, documents: Int, mismatch: Mismatch?, work: LibraryWork?): EmbedderCard {
        val size = Format.size(embedderBytes)
        val download = c.download
        return when {
            download == EmbedderDownload.Absent -> {
                EmbedderCard.Missing(embedderName, Format.dotted("Needed to index and search", size))
            }

            download is EmbedderDownload.Arriving -> {
                arriving(download.view)
            }

            work is LibraryWork.Rebuild -> {
                val (detail, progress) = passages("Rebuilding", work.step)
                EmbedderCard.Rebuilding(embedderName, detail, progress)
            }

            c.fit is EmbedderFit.DoesNotFit && !c.stale -> {
                EmbedderCard.DoesNotFit(embedderName, cause(c.fit), remedy(c.fit, c.replying))
            }

            mismatch != null -> {
                EmbedderCard.Mismatch(
                    embedderName,
                    "Built by another embedder. Rebuild to search.",
                    "Rebuilding indexes your ${count(documents, "document")} again with $embedderName. " +
                        "Nothing is deleted.",
                )
            }

            c.fit == null || c.stale -> {
                EmbedderCard.Checking(embedderName, "Checking it fits in memory.", rechecking = c.stale)
            }

            // only what nothing holds can go: an import, a rebuild, a search or a chat's turn holds it
            else -> {
                EmbedderCard.Ready(
                    embedderName,
                    Format.dotted("On this phone", size),
                    removable = work == null && !c.inUse,
                )
            }
        }
    }

    // the Models panel's own words, in the ring row's place
    private fun arriving(view: DownloadView): EmbedderCard =
        when (view.stage) {
            DownloadStage.Downloading -> {
                EmbedderCard.Getting(embedderName, Format.dotted("Downloading", view.detail), view.fraction)
            }

            DownloadStage.Waiting -> {
                EmbedderCard.Getting(embedderName, view.detail, 0f)
            }

            DownloadStage.Paused -> {
                EmbedderCard.Stalled(embedderName, Format.dotted("Paused", view.detail), view.fraction, "Resume")
            }

            DownloadStage.Stopped -> {
                EmbedderCard.Stalled(embedderName, view.detail, view.fraction, "Try again")
            }
        }

    // the estimate's budget is what is left after the room kept for the default model, so the words say which it is
    private fun cause(fit: EmbedderFit.DoesNotFit): String {
        val need = "Needs ${Format.size(fit.needBytes)} of memory"
        val free = fit.budgetBytes?.let { Format.size(it) }
        val isFree = free?.let { "$it is" } ?: "there isn't that much"
        return when {
            fit.beside == null -> {
                "$need, and $isFree free."
            }

            fit.besideLoaded -> {
                "$need, and $isFree free beside ${fit.beside}."
            }

            else -> {
                val left = free?.let { "$it is left" } ?: "there isn't that much left"
                "$need. With room kept for ${fit.beside}, $left."
            }
        }
    }

    private fun remedy(fit: EmbedderFit.DoesNotFit, replying: Boolean): Remedy? =
        when {
            fit.beside == null -> {
                null
            }

            fit.besideLoaded -> {
                Remedy(
                    Remedy.Kind.Unload,
                    "${fit.beside} is in memory",
                    if (replying) REPLY_HOLDS_IT else "The next chat loads it again.",
                    action = "Unload".takeUnless { replying },
                )
            }

            else -> {
                Remedy(
                    Remedy.Kind.ChangeDefault,
                    "Change the default model",
                    "Room is kept for it, so a chat can load.",
                )
            }
        }

    private fun bar(card: EmbedderCard): LibraryBar =
        when (card) {
            is EmbedderCard.Missing -> {
                LibraryBar(LibraryBar.Kind.Get, "Get ${Format.dotted(embedderName, Format.size(embedderBytes))}")
            }

            is EmbedderCard.Getting, is EmbedderCard.Stalled -> {
                LibraryBar(LibraryBar.Kind.Add, ADD, "You can add documents once $embedderName is here.")
            }

            is EmbedderCard.DoesNotFit -> {
                LibraryBar(LibraryBar.Kind.Add, ADD, "Adding needs room in memory for $embedderName.")
            }

            is EmbedderCard.Mismatch -> {
                LibraryBar(LibraryBar.Kind.Rebuild, "Rebuild the index")
            }

            is EmbedderCard.Rebuilding -> {
                LibraryBar(LibraryBar.Kind.Add, ADD, "You can add documents once the rebuild is done.")
            }

            // the answer a refusal left stands no longer, and adding was off for it: off for a reason that is true now
            is EmbedderCard.Checking -> {
                val checking = "Checking that $embedderName fits in memory.".takeIf { card.rechecking }
                LibraryBar(LibraryBar.Kind.Add, ADD, checking)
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
                IngestProgress.Saved -> "Saving" to 1f
                else -> passages("Indexing", step)
            }
        return LibraryItem.Adding(
            work.file.id,
            title(work.file.name),
            // a stop that was accepted is on its way: the row says so and has no ✕ to press again
            if (work.stop == LibraryWork.Import.Stop.Asked) "Stopping" else detail,
            progress,
            stoppable = work.stop == LibraryWork.Import.Stop.Possible,
        )
    }

    // fixed sentences: no exception's text reaches the screen

    /** Why an import, a search or a rebuild was refused for room. */
    fun noMemory() = "Not enough memory for $embedderName."

    private fun reason(reason: ImportFailure.Reason): String =
        when (reason) {
            ImportFailure.Reason.Unsupported -> refusal(ImportRefused.Reason.Unsupported)
            ImportFailure.Reason.TooLarge -> refusal(ImportRefused.Reason.TooLarge)
            ImportFailure.Reason.NoText -> refusal(ImportRefused.Reason.NoText)
            ImportFailure.Reason.Unreadable -> refusal(ImportRefused.Reason.Unreadable)
            ImportFailure.Reason.PdfTooLarge -> refusal(ImportRefused.Reason.PdfTooLarge)
            ImportFailure.Reason.PdfNoText -> refusal(ImportRefused.Reason.PdfNoText)
            ImportFailure.Reason.PdfProtected -> refusal(ImportRefused.Reason.PdfProtected)
            ImportFailure.Reason.NoPdfReader -> refusal(ImportRefused.Reason.NoPdfReader)
            ImportFailure.Reason.RebuildRunning -> "The library is being rebuilt."
            ImportFailure.Reason.NeedsRebuild -> "Rebuild the index first."
            ImportFailure.Reason.NoMemory -> noMemory()
            ImportFailure.Reason.Other -> "Something went wrong while indexing it."
        }
}

/** Why a picked file was refused, in the Library and in a chat. */
internal fun refusal(reason: ImportRefused.Reason): String =
    when (reason) {
        ImportRefused.Reason.Unsupported -> "Only text, Markdown and PDF."
        ImportRefused.Reason.TooLarge -> "It's larger than $MAX_SIZE."
        ImportRefused.Reason.NoText -> "It has no text."
        ImportRefused.Reason.Unreadable -> "It couldn't be opened."
        ImportRefused.Reason.PdfTooLarge -> "Its text is larger than $MAX_SIZE."
        ImportRefused.Reason.PdfNoText -> "It has no text. It may be a scan."
        ImportRefused.Reason.PdfProtected -> "It's password-protected or uses security this phone can't read."
        ImportRefused.Reason.NoPdfReader -> "Reading PDFs needs Android 12 with a recent system update."
    }

private const val ADD = "Add a document"
private const val SNIPPET_LINES = 2
private const val FAILED_LEAD = "Couldn't add."
private const val REPLY_HOLDS_IT = "A reply is using it."
private val MAX_SIZE = "${TextImport.MAX_BYTES / TextImport.BYTES_PER_MIB}\u00A0MB"

// "Reading page 3 of 12" and its ring, for a PDF; any other file is read at once
internal fun reading(pages: PagesRead?): Pair<String, Float> =
    if (pages == null) {
        "Reading" to 0f
    } else {
        "Reading page ${pages.done} of ${pages.of}" to pages.done.toFloat() / pages.of
    }

// "Indexing · 16 of 40 passages" and its ring; a step that isn't counting yet is the bare verb
internal fun passages(verb: String, step: IngestProgress?): Pair<String, Float> =
    when (step) {
        is IngestProgress.Chunked -> counted(verb, 0, step.chunks)
        is IngestProgress.Embedded -> counted(verb, step.done, step.of)
        IngestProgress.Saved, null -> verb to 0f
    }

private fun counted(verb: String, done: Int, of: Int) =
    Format.dotted(verb, "$done of $of\u00A0passages") to if (of > 0) done.toFloat() / of else 0f

// the document's title, with the heading the passage sits under; its first two lines
internal fun searchHit(hit: Hit) =
    SearchHit(
        "${hit.documentId}:${hit.start}",
        Format.dotted(hit.title, hit.headings.lastOrNull()),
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
        Format.dotted(kind(info.source), pages?.let { count(it, "page") }, count(info.chunks, "passage")),
        removable,
    )

// by the extension the file came with; a source that says nothing of its type names none
private fun kind(source: String?): String? =
    when (source?.substringAfterLast('.', "")?.lowercase()) {
        "md", "markdown" -> "Markdown"
        "txt", "text" -> "Text"
        "pdf" -> "PDF"
        else -> null
    }

// an adding row names the file without its extension, as the document it will be does
internal fun title(name: String) = name.substringBeforeLast('.').ifBlank { name }

internal fun count(n: Int, noun: String): String = if (n == 1) "1\u00A0$noun" else "$n\u00A0${noun}s"
