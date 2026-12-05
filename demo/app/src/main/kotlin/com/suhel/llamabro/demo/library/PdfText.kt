package com.suhel.llamabro.demo.library

import android.content.ContentResolver
import android.graphics.pdf.PdfRenderer
import android.graphics.pdf.PdfRendererPreV
import android.net.Uri
import android.os.Build
import android.os.ext.SdkExtensions
import androidx.annotation.RequiresApi
import androidx.annotation.RequiresExtension
import com.suhel.llamabro.demo.text.Untranslated
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import okio.utf8Size
import java.io.IOException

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
@Untranslated("a diagnostic for the log and tests; the person reads ImportRefused's line")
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

/** A document's pages, one open at a time: both renderers refuse to close while a page is open. */
internal interface PageSource : AutoCloseable {
    val pageCount: Int

    /** The text of page [index], one string per text content. */
    fun textOf(index: Int): List<String>
}

/** Opens the PDF at [uri] with the platform reader [path] names; it may throw what the renderers throw. */
internal fun openPdf(resolver: ContentResolver, path: PdfReadPath, uri: Uri): PageSource {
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

/** How far reading a PDF has come: [done] of its [of] pages. */
data class PagesRead(val done: Int, val of: Int)

/**
 * Reads a PDF's text with the platform's reader (D194). [open] opens the document and may throw what the renderers
 * throw.
 */
internal class PdfText(private val path: PdfReadPath, private val open: (Uri) -> PageSource) {
    /**
     * The text of each page of [uri], telling [onPage] after each; blocking between pages, so call it off the main
     * thread. It stops as soon as the pages hold more than [maxBytes] of UTF-8, rather than keep them all.
     * @throws ImportRefused when the phone has no reader, or the file can't be opened, read or kept, or has no text.
     */
    suspend fun pages(uri: Uri, maxBytes: Int, onPage: suspend (PagesRead) -> Unit): List<String> {
        refuseIf(path is PdfReadPath.Unsupported, ImportRefused.Reason.NoPdfReader)
        val pages =
            reading { open(uri) }.use { source ->
                val count = reading { source.pageCount }
                var bytes = 0L
                List(count) { index ->
                    currentCoroutineContext().ensureActive()
                    val text = reading { source.textOf(index) }.joinToString("\n")
                    bytes += text.utf8Size()
                    refuseIf(bytes > maxBytes, ImportRefused.Reason.PdfTooLarge)
                    text.also { onPage(PagesRead(index + 1, count)) }
                }
            }
        refuseIf(pages.all { it.isBlank() }, ImportRefused.Reason.PdfNoText)
        return pages
    }

    // only the platform's own calls: what [onPage] throws (a stop) is never taken for a file that can't be read
    private inline fun <T> reading(call: () -> T): T =
        try {
            call()
        } catch (_: SecurityException) {
            // a password, or a security scheme the reader lacks: the platform doesn't say which
            throw ImportRefused(ImportRefused.Reason.PdfProtected)
        } catch (_: IOException) {
            throw ImportRefused(ImportRefused.Reason.Unreadable)
        } catch (_: IllegalArgumentException) {
            // a descriptor that can't seek
            throw ImportRefused(ImportRefused.Reason.Unreadable)
        } catch (_: IllegalStateException) {
            throw ImportRefused(ImportRefused.Reason.Unreadable)
        }
}

/**
 * [pages] as the Markdown the library cuts into passages: each under a "Page N" heading, which its passages' sources
 * then name. A line of the PDF's own that would read as a heading or open a code block is escaped, or it would take
 * the place of the page's heading, or hide every heading after it.
 */
internal fun pagesAsMarkdown(pages: List<String>): String =
    pages
        .mapIndexed { index, text ->
            "# Page ${index + 1}\n\n" +
                text.lineSequence().joinToString("\n") { line ->
                    val words = line.trimStart()
                    if (MARKUP.any(words::startsWith)) line.dropLast(words.length) + "\\" + words else line
                }
        }.joinToString("\n\n")

private val MARKUP = listOf("#", "```", "~~~")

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
