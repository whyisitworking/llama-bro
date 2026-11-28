package com.suhel.llamabro.demo.ui.debug

import android.content.ContentResolver
import android.graphics.pdf.PdfRenderer
import android.graphics.pdf.PdfRendererPreV
import android.net.Uri
import android.os.Build
import android.os.ext.SdkExtensions
import androidx.annotation.RequiresApi
import androidx.annotation.RequiresExtension
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.IOException
import kotlin.time.TimeSource

/** Which platform class reads a PDF's text on this phone, from its API level and its S SDK extension. */
sealed interface PdfReadPath {
    /** `PdfRenderer.Page.getTextContents()`, in the framework from Android 15. */
    data object Renderer : PdfReadPath

    /** `PdfRendererPreV.Page.getTextContents()`: the same reader, backported to Android 12 to 14 by the S extension. */
    data object PreV : PdfReadPath

    /** No platform reader; [reason] says what the phone lacks. */
    data class Unsupported(val reason: String) : PdfReadPath
}

/**
 * The reader for a phone running [sdkInt] with S extension [sExtension] (0 when the phone has none). Both inputs are
 * parameters so each branch can be tested on the host; [currentPdfReadPath] supplies the phone's.
 */
fun pdfReadPath(sdkInt: Int, sExtension: Int): PdfReadPath =
    when {
        sdkInt >= Build.VERSION_CODES.VANILLA_ICE_CREAM -> {
            PdfReadPath.Renderer
        }

        sdkInt < Build.VERSION_CODES.S -> {
            PdfReadPath.Unsupported("PDF text needs Android 12 (API 31) or later; this phone is on API $sdkInt.")
        }

        sExtension < PRE_V_MIN_EXTENSION -> {
            PdfReadPath.Unsupported(
                "PDF text needs SDK extension S $PRE_V_MIN_EXTENSION or later on Android 12 to 14; " +
                    "this phone has $sExtension.",
            )
        }

        else -> {
            PdfReadPath.PreV
        }
    }

/** The reader for the phone this runs on. */
fun currentPdfReadPath(): PdfReadPath = pdfReadPath(Build.VERSION.SDK_INT, currentSExtension() ?: 0)

/** The phone's S SDK extension version, or null before Android 12, where the extension does not exist. */
fun currentSExtension(): Int? =
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        SdkExtensions.getExtensionVersion(Build.VERSION_CODES.S)
    } else {
        null
    }

/** The first S extension version that carries `PdfRendererPreV` (api-versions.xml: `sdks="31:13,…"`). */
private const val PRE_V_MIN_EXTENSION = 13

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

/** A document's pages, one open at a time: both renderers refuse to close while a page is open. */
internal interface PageSource : AutoCloseable {
    val pageCount: Int

    /** The text of page [index], one string per text content. */
    fun textOf(index: Int): List<String>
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
            PlatformPdfText(path, { uri -> openRenderer(resolver, path, uri) })

        private fun openRenderer(resolver: ContentResolver, path: PdfReadPath, uri: Uri): PageSource {
            val descriptor = resolver.openFileDescriptor(uri, "r") ?: throw IOException("The provider gave no file")
            // the renderer owns the descriptor and closes it with itself; until it does, a failure leaves it ours
            return runCatching {
                if (path == PdfReadPath.Renderer && Build.VERSION.SDK_INT >= Build.VERSION_CODES.VANILLA_ICE_CREAM) {
                    RendererPages(PdfRenderer(descriptor))
                } else if (path == PdfReadPath.PreV && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
                    SdkExtensions.getExtensionVersion(Build.VERSION_CODES.S) >= PRE_V_MIN_EXTENSION
                ) {
                    PreVPages(PdfRendererPreV(descriptor))
                } else {
                    error("$path does not match this phone")
                }
            }.onFailure { descriptor.close() }.getOrThrow()
        }
    }
}

private const val NEEDS_PASSWORD =
    "Couldn't open this PDF: it needs a password, or uses a security scheme the reader doesn't support."

private const val UNREADABLE = "Couldn't read this PDF."

@RequiresApi(Build.VERSION_CODES.VANILLA_ICE_CREAM)
private class RendererPages(private val renderer: PdfRenderer) : PageSource {
    override val pageCount get() = renderer.pageCount

    override fun textOf(index: Int) = renderer.openPage(index).use { page -> page.textContents.map { it.text } }

    override fun close() = renderer.close()
}

@RequiresExtension(extension = Build.VERSION_CODES.S, version = 13)
private class PreVPages(private val renderer: PdfRendererPreV) : PageSource {
    override val pageCount get() = renderer.pageCount

    override fun textOf(index: Int) = renderer.openPage(index).use { page -> page.textContents.map { it.text } }

    override fun close() = renderer.close()
}
