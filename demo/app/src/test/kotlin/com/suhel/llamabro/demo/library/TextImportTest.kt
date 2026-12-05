package com.suhel.llamabro.demo.library

import android.content.ContentProvider
import android.content.ContentValues
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.provider.OpenableColumns
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import java.io.File

/** A picked file read through the ContentResolver: text and Markdown come in, anything else is refused with why. */
@RunWith(AndroidJUnit4::class)
class TextImportTest {
    private val resolver = ApplicationProvider.getApplicationContext<android.app.Application>().contentResolver

    /** What opening a PDF gives: its pages, or what the platform throws. */
    private var openPdf: () -> List<String> = { error("no PDF here") }
    private var closed = false

    private fun importOn(path: PdfReadPath) =
        TextImport(
            resolver,
            PdfText(path) {
                val pages = openPdf()
                object : PageSource {
                    override val pageCount = pages.size

                    override fun textOf(index: Int) = listOf(pages[index])

                    override fun close() {
                        closed = true
                    }
                }
            },
            "The file",
        )

    private val import = importOn(PdfReadPath.Renderer)

    @Before fun provide() {
        Files.entries.clear()
        Files.unreadable.clear()
        Robolectric.setupContentProvider(Files::class.java, AUTHORITY)
    }

    private fun file(name: String, type: String?, bytes: ByteArray): Uri {
        val uri = Uri.parse("content://$AUTHORITY/${Files.entries.size}")
        Files.entries[uri.toString()] = Triple(name, type, bytes)
        return uri
    }

    private fun read(uri: Uri) = runBlocking { import.document(uri) }.document

    private fun refusal(uri: Uri): ImportRefused.Reason =
        try {
            read(uri)
            fail("$uri was read")
            error("unreachable")
        } catch (e: ImportRefused) {
            e.reason
        }

    @Test fun markdownAndTextImport() {
        val notes = file("Trip notes.md", "text/markdown", "# Trip\n\nPack light.".toByteArray())
        val plain = file("todo.txt", "text/plain", "Milk, eggs.".toByteArray())

        val markdown = read(notes)
        assertEquals("Trip notes", markdown.title)
        assertEquals("Trip notes.md", markdown.source)
        assertEquals("# Trip\n\nPack light.", markdown.text)
        assertEquals("todo", read(plain).title)
        assertEquals("Milk, eggs.", read(plain).text)
    }

    @Test fun aByteOrderMarkIsNotText() {
        // EF BB BF, the UTF-8 byte-order mark some editors write first
        val bom = byteArrayOf(0xEF.toByte(), 0xBB.toByte(), 0xBF.toByte())
        val notes = file("Trip notes.md", "text/markdown", bom + "# Trip\n\nPack light.".toByteArray())
        assertEquals("# Trip\n\nPack light.", read(notes).text)
    }

    @Test fun theIdIsTheUrisAndStaysTheSame() {
        val a = file("a.md", "text/markdown", "One.".toByteArray())
        val b = file("b.md", "text/markdown", "Two.".toByteArray())
        assertEquals(read(a).id, read(a).id)
        assertNotEquals(read(a).id, read(b).id)
        assertTrue(read(a).id, read(a).id.matches(Regex("[0-9a-f]{16}")))
    }

    @Test fun markdownALabelDoesNotKnowIsReadByItsName() {
        // some file providers call a .md file application/octet-stream
        val notes = file("notes.markdown", "application/octet-stream", "Hello.".toByteArray())
        assertEquals("Hello.", read(notes).text)
    }

    @Test fun unsupportedTypeIsRefusedWithReason() {
        val photo = file("cat.jpg", "image/jpeg", byteArrayOf(1, 2, 3))
        val empty = file("blank.txt", "text/plain", " \n ".toByteArray())

        assertEquals(ImportRefused.Reason.Unsupported, refusal(photo))
        assertEquals(ImportRefused.Reason.NoText, refusal(empty))
    }

    private fun pdf(name: String = "Lease.pdf", type: String = "application/pdf") =
        file(name, type, "%PDF-1.7".toByteArray())

    @Test fun aPdfsPagesEachComeUnderTheirHeadingAndAreCounted() {
        openPdf = { listOf("Rent is due monthly.", "Pets are allowed.") }
        val read = mutableListOf<PagesRead>()
        val lease = runBlocking { import.document(pdf()) { read += it } }
        assertEquals("# Page 1\n\nRent is due monthly.\n\n# Page 2\n\nPets are allowed.", lease.document.text)
        assertEquals("Lease", lease.document.title)
        assertEquals("Lease.pdf", lease.document.source)
        assertEquals(2, lease.pages)
        assertEquals(listOf(PagesRead(1, 2), PagesRead(2, 2)), read)
        assertTrue("the PDF is closed", closed)
        assertEquals("by its name", 2, runBlocking { import.read(pdf(type = "application/octet-stream")) }.pages)
    }

    @Test fun aPdfsOwnMarkupNeverHidesAPagesHeading() {
        val text = pagesAsMarkdown(listOf("# Rent\n  ```\n~~~ a", "two"))
        assertEquals("# Page 1\n\n\\# Rent\n  \\```\n\\~~~ a\n\n# Page 2\n\ntwo", text)
    }

    @Test fun aPdfThatCantBeTakenIsRefusedWithReason() {
        fun refusedWhen(open: () -> List<String>): ImportRefused.Reason {
            openPdf = open
            return refusal(pdf())
        }
        assertEquals(ImportRefused.Reason.PdfNoText, refusedWhen { listOf("", " \n") })
        assertEquals(ImportRefused.Reason.PdfProtected, refusedWhen { throw SecurityException("password") })
        assertEquals(ImportRefused.Reason.Unreadable, refusedWhen { throw java.io.IOException("corrupt") })
        val half = "é".repeat(TextImport.MAX_BYTES / 4 + 1)
        assertEquals("the limit is in bytes", ImportRefused.Reason.PdfTooLarge, refusedWhen { listOf(half, half) })
    }

    @Test fun aPhoneWithNoPdfReaderRefusesAPdfAndStillReadsText() {
        val old = importOn(pdfReadPath(sdkInt = 30, sExtension = 0))
        val refused = runCatching { runBlocking { old.read(pdf()) } }.exceptionOrNull() as ImportRefused
        assertEquals(ImportRefused.Reason.NoPdfReader, refused.reason)
        assertEquals("Hi.", runBlocking { old.read(file("a.txt", "text/plain", "Hi.".toByteArray())) }.text)
    }

    @Test fun aFileTooLargeIsRefused() {
        val big = file("dump.txt", "text/plain", ByteArray(TextImport.MAX_BYTES + 1) { 'a'.code.toByte() })
        assertEquals(ImportRefused.Reason.TooLarge, refusal(big))
    }

    @Test fun theNameIsTheProvidersAndFallsBackToTheUrisLastPart() {
        val notes = file("Trip notes.md", "text/markdown", "Hi.".toByteArray())
        assertEquals("Trip notes.md", runBlocking { import.nameOf(notes) })
        assertEquals("elsewhere", runBlocking { import.nameOf(Uri.parse("content://nobody/dir/elsewhere")) })
    }

    @Test fun aFileThatCannotBeOpenedIsRefusedAsUnreadable() {
        val gone = file("gone.txt", "text/plain", "x".toByteArray())
        Files.unreadable += gone.toString()
        assertEquals(ImportRefused.Reason.Unreadable, refusal(gone))
    }

    /** A file provider over [entries]: uri to its display name, type and bytes. */
    class Files : ContentProvider() {
        override fun onCreate() = true

        override fun getType(uri: Uri): String? = entries[uri.toString()]?.second

        override fun query(
            uri: Uri,
            projection: Array<out String>?,
            selection: String?,
            selectionArgs: Array<out String>?,
            sortOrder: String?,
        ): Cursor {
            val (name, _, bytes) = entries.getValue(uri.toString())
            return MatrixCursor(arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE)).apply {
                addRow(arrayOf<Any>(name, bytes.size.toLong()))
            }
        }

        override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor {
            if (uri.toString() in unreadable) throw java.io.FileNotFoundException("gone")
            val file =
                File
                    .createTempFile(
                        "import",
                        ".bin",
                    ).apply { writeBytes(entries.getValue(uri.toString()).third) }
            file.deleteOnExit()
            return ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
        }

        override fun insert(uri: Uri, values: ContentValues?): Uri? = null

        override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?) = 0

        override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?) = 0

        companion object {
            val entries = mutableMapOf<String, Triple<String, String?, ByteArray>>()

            /** Files whose provider can't open them: a permission revoked, a file gone. */
            val unreadable = mutableSetOf<String>()
        }
    }

    private companion object {
        const val AUTHORITY = "com.suhel.llamabro.demo.test.files"
    }
}
