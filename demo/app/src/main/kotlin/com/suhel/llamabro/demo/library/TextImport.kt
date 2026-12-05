package com.suhel.llamabro.demo.library

import android.content.ContentResolver
import android.net.Uri
import android.provider.OpenableColumns
import com.suhel.llamabro.rag.Document
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.security.MessageDigest

/**
 * A picked file the library can't take, and [reason] why. The page says each reason in a sentence of its own, so no
 * exception's text reaches the screen.
 */
class ImportRefused(val reason: Reason) : Exception(reason.name) {
    enum class Reason {
        Unsupported,
        TooLarge,
        NoText,
        Unreadable,

        /** A PDF whose text is too large, whatever the size of the file. */
        PdfTooLarge,

        /** A PDF with no text on any page: it may be a scan (no OCR, D194). */
        PdfNoText,

        /** A PDF that needs a password, or uses a security scheme the reader lacks. */
        PdfProtected,

        /** This phone has no PDF reader (D194). */
        NoPdfReader,
    }
}

/** @throws ImportRefused with [reason] when [refused]. */
internal fun refuseIf(refused: Boolean, reason: ImportRefused.Reason) {
    if (refused) throw ImportRefused(reason)
}

/** A library [document] read from a picked file, and how many [pages] it has when it is a PDF. */
class ReadDocument(val document: Document, val pages: Int? = null)

/** A picked file's [text] under its own [name], and how many [pages] it has when it is a PDF. */
class ReadFile(val name: String, val text: String, val pages: Int? = null)

/**
 * Reads the text of a file the system picker gave (docs/design/rag.md): text, Markdown and PDF (D194), by the type its
 * provider gives or, when that says nothing useful (`application/octet-stream`), by its name. A PDF's pages come as
 * Markdown, each under its "Page N" heading.
 */
class TextImport internal constructor(
    private val resolver: ContentResolver,
    private val pdf: PdfText,
    /** The name of a file whose provider gives none, in the phone's language. */
    private val unnamed: String,
) {
    constructor(resolver: ContentResolver, unnamed: String, path: PdfReadPath = currentPdfReadPath()) :
        this(resolver, PdfText(path) { uri -> openPdf(resolver, path, uri) }, unnamed)

    /**
     * Reads [uri], telling [onPage] after each page of a PDF.
     * @throws ImportRefused for a type it doesn't read, more than [MAX_BYTES] (of a PDF's text, else of the file), one
     * with no text, or one it can't open.
     */
    suspend fun read(uri: Uri, onPage: suspend (PagesRead) -> Unit = {}): ReadFile =
        withContext(Dispatchers.IO) {
            val name = nameOf(uri)
            when (kindOf(name, resolver.getType(uri))) {
                Kind.Text -> {
                    ReadFile(name, text(uri))
                }

                Kind.Pdf -> {
                    val pages = pdf.pages(uri, MAX_BYTES, onPage)
                    ReadFile(name, pagesAsMarkdown(pages), pages.size)
                }
            }
        }

    /**
     * As [read], as a library document: titled by the file's name without its extension, its name the source, and the
     * id a hash of its URI, so importing the same file again replaces it in the library.
     */
    suspend fun document(uri: Uri, onPage: suspend (PagesRead) -> Unit = {}): ReadDocument {
        val file = read(uri, onPage)
        val title = file.name.substringBeforeLast('.').ifBlank { file.name }
        return ReadDocument(Document(idOf(uri), title, file.text, file.name), file.pages)
    }

    private fun text(uri: Uri): String {
        val bytes =
            try {
                resolver.openInputStream(uri)?.use { it.readAtMost(MAX_BYTES + 1) }
            } catch (_: IOException) {
                null
            } catch (_: SecurityException) {
                // access to a picked file can be revoked
                null
            } ?: throw ImportRefused(ImportRefused.Reason.Unreadable)
        refuseIf(bytes.size > MAX_BYTES, ImportRefused.Reason.TooLarge)
        val text = bytes.toString(Charsets.UTF_8).removePrefix(BYTE_ORDER_MARK)
        refuseIf(text.isBlank(), ImportRefused.Reason.NoText)
        return text
    }

    internal enum class Kind { Text, Pdf }

    /** The file's own name, as its provider gives it; its URI's last part, or [unnamed], when it gives none. */
    suspend fun nameOf(uri: Uri): String =
        withContext(Dispatchers.IO) {
            val displayed =
                try {
                    resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
                        if (cursor.moveToFirst()) cursor.getString(0)?.takeIf { it.isNotBlank() } else null
                    }
                } catch (_: SecurityException) {
                    null
                }
            displayed ?: uri.lastPathSegment ?: unnamed
        }

    companion object {
        /** Larger than a book; a file over it is refused rather than read into memory whole. */
        const val MAX_BYTES = 8 * 1024 * 1024
        const val BYTES_PER_MIB = 1024 * 1024

        // written as an escape: the character itself is invisible, and was once lost in an edit
        private const val BYTE_ORDER_MARK = "\uFEFF"
        private const val ID_HEX_CHARS = 16
        private const val HEX = 16
        private val TEXT_NAMES = setOf("txt", "text", "md", "markdown")

        private const val PDF = "application/pdf"

        /** The types the system picker offers: text, PDF, and the label some providers give any file. */
        val PICKER_TYPES = arrayOf("text/*", "text/markdown", PDF, "application/octet-stream")

        /** @throws ImportRefused unless [type] (or, without a useful one, [name]) is text, Markdown or PDF. */
        internal fun kindOf(name: String, type: String?): Kind {
            val extension = name.substringAfterLast('.', "").lowercase()
            val byName = type == null || type == "application/octet-stream"
            return when {
                type == PDF || (byName && extension == "pdf") -> Kind.Pdf
                type?.startsWith("text/") == true || (byName && extension in TEXT_NAMES) -> Kind.Text
                else -> throw ImportRefused(ImportRefused.Reason.Unsupported)
            }
        }

        /** The first 16 hex characters of the URI's SHA-256: one id per file the picker names. */
        internal fun idOf(uri: Uri): String =
            MessageDigest
                .getInstance("SHA-256")
                .digest(uri.toString().toByteArray())
                .joinToString("") { it.toUByte().toString(HEX).padStart(2, '0') }
                .take(ID_HEX_CHARS)
    }
}

// at most [limit] bytes (InputStream.readNBytes is API 33)
private fun InputStream.readAtMost(limit: Int): ByteArray {
    val out = ByteArrayOutputStream()
    val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
    while (out.size() < limit) {
        val read = read(buffer, 0, minOf(buffer.size, limit - out.size()))
        if (read < 0) break
        out.write(buffer, 0, read)
    }
    return out.toByteArray()
}
