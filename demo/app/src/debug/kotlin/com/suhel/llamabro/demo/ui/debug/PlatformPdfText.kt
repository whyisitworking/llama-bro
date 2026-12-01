package com.suhel.llamabro.demo.ui.debug

import android.content.ContentResolver
import android.net.Uri
import com.suhel.llamabro.demo.library.PageSource
import com.suhel.llamabro.demo.library.PdfReadPath
import com.suhel.llamabro.demo.library.openPdf
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.IOException
import kotlin.time.TimeSource

/** What reading one PDF gave. */
sealed interface PdfTextResult {
    /**
     * The text of every page, [pages] long; [items] is how many text contents the platform returned and [characters]
     * their summed length. Every time runs from the start of the read, so each includes the ones before it:
     * [openMillis] is the descriptor and the document's load, [firstPageMillis] reaches the end of the first page's
     * text, [totalMillis] the end of the last page's. Closing the document and sampling memory are not in any of them.
     * [openSample] is the memory taken after the last page with the document still open, when it was asked for.
     */
    data class Extracted(
        val pages: Int,
        val items: Int,
        val characters: Int,
        val text: String,
        val openMillis: Long,
        val firstPageMillis: Long,
        val totalMillis: Long,
        val openSample: PssSample?,
    ) : PdfTextResult

    /** This phone has no platform reader. */
    data class Unsupported(val reason: String) : PdfTextResult

    /** The file could not be read: [reason] is one plain sentence for the screen, [detail] the exception for logs. */
    data class Failed(val reason: String, val detail: String) : PdfTextResult
}

/**
 * Reads the text of a PDF from its content [Uri] with the platform's own renderer, [path] deciding which. The platform
 * calls block, so they run on [dispatcher]. [openSource] opens a document and may throw what the renderers throw;
 * [sample] reads the process's memory.
 */
class PlatformPdfText internal constructor(
    private val path: PdfReadPath,
    private val openSource: (Uri) -> PageSource,
    private val dispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val sample: () -> PssSample = PssSample::now,
) {
    /**
     * Reads [uri], reporting after each page how many of the document's pages are done. [sampleOpen] takes the memory
     * sample while the document is still open, which only the run that measures memory needs.
     */
    suspend fun extract(
        uri: Uri,
        sampleOpen: Boolean = false,
        onPage: (done: Int, total: Int) -> Unit = { _, _ -> },
    ): PdfTextResult =
        when (path) {
            is PdfReadPath.Unsupported -> PdfTextResult.Unsupported(path.reason)
            else -> withContext(dispatcher) { read(uri, sampleOpen, onPage) }
        }

    private suspend fun read(uri: Uri, sampleOpen: Boolean, onPage: (Int, Int) -> Unit): PdfTextResult {
        val started = TimeSource.Monotonic.markNow()
        return runCatching {
            openSource(uri).use { source ->
                collect(source, started, sampleOpen, onPage)
            }
        }.getOrElse { failure ->
            when (failure) {
                is CancellationException -> throw failure

                // the renderers throw it for a file that asks for a password or uses a security scheme they lack
                is SecurityException -> failed(NEEDS_PASSWORD, failure)

                // a descriptor that is not seekable is an IllegalArgumentException, a closed document a state error
                is IOException, is IllegalArgumentException, is IllegalStateException -> failed(UNREADABLE, failure)

                else -> throw failure
            }
        }
    }

    private fun failed(reason: String, cause: Throwable) =
        PdfTextResult.Failed(reason, cause.message ?: cause.javaClass.simpleName)

    private suspend fun collect(
        source: PageSource,
        started: TimeSource.Monotonic.ValueTimeMark,
        sampleOpen: Boolean,
        onPage: (Int, Int) -> Unit,
    ): PdfTextResult.Extracted {
        val openMillis = started.elapsedNow().inWholeMilliseconds
        val count = source.pageCount

        suspend fun pageText(index: Int): List<String> {
            currentCoroutineContext().ensureActive()
            return source.textOf(index).also { onPage(index + 1, count) }
        }
        val first = (0 until minOf(count, 1)).map { pageText(it) }
        val firstPageMillis = started.elapsedNow().inWholeMilliseconds
        val pages = first + (1 until count).map { pageText(it) }
        val totalMillis = started.elapsedNow().inWholeMilliseconds
        return PdfTextResult.Extracted(
            pages = count,
            items = pages.sumOf { it.size },
            characters = pages.sumOf { page -> page.sumOf { it.length } },
            text = pages.joinToString("\n\n") { it.joinToString("\n") },
            openMillis = openMillis,
            firstPageMillis = firstPageMillis,
            totalMillis = totalMillis,
            openSample = if (sampleOpen) sample() else null,
        )
    }

    companion object {
        /** The reader for [path] over the files [resolver] opens. */
        fun create(resolver: ContentResolver, path: PdfReadPath) =
            PlatformPdfText(path, { uri -> openPdf(resolver, path, uri) })
    }
}

private const val NEEDS_PASSWORD =
    "Couldn't open this PDF: it needs a password, or uses a security scheme the reader doesn't support."

private const val UNREADABLE = "Couldn't read this PDF."
