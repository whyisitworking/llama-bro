package com.suhel.llamabro.demo.library

import android.net.Uri
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.suhel.llamabro.DevicePolicy
import com.suhel.llamabro.ModelSource
import com.suhel.llamabro.ModelTask
import com.suhel.llamabro.demo.eventually
import com.suhel.llamabro.demo.letAWrongActionLand
import com.suhel.llamabro.demo.tearDown
import com.suhel.llamabro.hub.HfModel
import com.suhel.llamabro.rag.Chunker
import com.suhel.llamabro.rag.Document
import com.suhel.llamabro.rag.DocumentInfo
import com.suhel.llamabro.rag.EmbeddingFormat
import com.suhel.llamabro.rag.Library
import com.suhel.llamabro.testing.FakeLlamaBro
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.job
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import okio.ByteString.Companion.encodeUtf8
import okio.FileSystem
import okio.ForwardingFileSystem
import okio.IOException
import okio.Path
import okio.Path.Companion.toPath
import okio.Source
import okio.fakefilesystem.FakeFileSystem
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import org.junit.runner.RunWith
import java.util.concurrent.CountDownLatch

/** The demo's library: documents imported, embedded and listed, removed, and rebuilt for a new embedder. */
@RunWith(AndroidJUnit4::class)
class LibraryRepositoryTest {
    private val bge = HfModel.parse("ggml-org/bge-small-en-v1.5-Q8_0-GGUF:Q8_0")
    private val fs = FakeFileSystem()
    private val dir = "/data/no_backup/library".toPath()
    private val fake = FakeLlamaBro()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var fits: Boolean? = true
    private val host =
        EmbedderHost(
            fake.llamaBro,
            source = { ModelSource.file("/fake/${it.repo}.gguf") },
            policy = { DevicePolicy.Auto },
            estimate = { _, _, _ -> EmbedderEstimate(fits, needBytes = 90_000_000, budgetBytes = 40_000_000) },
            beside = { ChatBeside("Gemma 3 4B", reserveBytes = 0, loaded = true) },
            scope = scope,
        )

    // one passage per paragraph
    private val chunker = Chunker(maxTokens = 8, overlap = 0f)
    private val files = mutableMapOf<String, Document>()

    @Volatile private var whenChunking: () -> Unit = {}
    private val repository =
        LibraryRepository(fs, dir, host, bge, scope, read = { uri, _ -> ReadDocument(read(uri), pages) }, chunker = {
            whenChunking()
            chunker
        })

    @After fun stop() {
        tearDown("host.release()", wait = { host.release() }) {
            scope.cancel()
        }
    }

    /** How many files were read: each import reads its own, once it is the work under way. */
    private val reads = MutableStateFlow(0)

    /** While set, a file's read waits for it. */
    @Volatile private var holding: CompletableDeferred<Unit>? = null

    /** What a read says of its file's pages: none, unless a test imports a PDF. */
    private var pages: Int? = null

    private suspend fun read(uri: Uri): Document {
        reads.update { it + 1 }
        holding?.await()
        return files.getValue(uri.toString())
    }

    private suspend fun LibraryRepository.idle(): LibraryActivity =
        withTimeout(PROMPTLY) { activity.first { it.work == null && it.waiting.isEmpty() } }

    /** Imports [uri] to its end: what the library is doing then. */
    private suspend fun LibraryRepository.add(uri: Uri): LibraryActivity {
        val before = reads.value
        import(uri, uri.lastPathSegment.orEmpty())
        withTimeout(PROMPTLY) { reads.first { it > before } }
        return idle()
    }

    private fun unit(i: Int, dims: Int = 4) = FloatArray(dims) { if (it == i % dims) 1f else 0f }

    private fun file(name: String, vararg paragraphs: String): Uri {
        val uri = Uri.parse("content://files/$name")
        files[uri.toString()] =
            Document(name.substringBefore('.'), name.substringBefore('.'), paragraphs.joinToString("\n\n"), name)
        return uri
    }

    @Test fun anImportedFileIsListed() =
        runBlocking {
            assertEquals(emptyList<DocumentInfo>(), repository.documents.first())
            val notes = file("notes.md", "Para 00 text.", "Para 01 text.")
            fake.embeddings(unit(0)) // the library's probe
            fake.embeddings(unit(1), unit(2))
            assertEquals(LibraryActivity(), repository.add(notes))
            assertEquals(listOf(DocumentInfo("notes", "notes", "notes.md", 2)), repository.documents.first())
        }

    @Test fun aStoppedImportCommitsNothingAndTheNextRuns() =
        runBlocking {
            fake.embeddings(unit(0))
            fake.embeddings(unit(1))
            repository.add(file("a.md", "Para 00 text."))

            val stopped = file("b.md", "Para 01 text.")
            holding = CompletableDeferred()
            val before = reads.value
            repository.import(stopped, "b.md")
            reads.first { it > before }
            repository.cancelImport(stopped.toString())
            assertEquals("a stop is not a failure", LibraryActivity(), repository.idle())
            holding = null

            fake.embeddings(unit(1))
            repository.add(file("c.md", "Para 03 text."))
            assertEquals(listOf("a", "c"), repository.documents.first().map { it.id })
        }

    @Test fun importingTheSameFileAgainReplacesIt() =
        runBlocking {
            val notes = file("notes.md", "Para 00 text.")
            fake.embeddings(unit(0))
            fake.embeddings(unit(1))
            repository.add(notes)
            file("notes.md", "Para 00 text.", "Para 01 text.")
            fake.embeddings(unit(1), unit(2))
            repository.add(notes)

            assertEquals(listOf(DocumentInfo("notes", "notes", "notes.md", 2)), repository.documents.first())
        }

    @Test fun aDocumentsTextIsKeptForItsSourcesUntilItIsRemoved() =
        runBlocking {
            val texts = "/data/no_backup/library-texts".toPath()
            val keeping =
                LibraryRepository(
                    fs,
                    dir,
                    host,
                    bge,
                    scope,
                    read = { uri, _ -> ReadDocument(read(uri), pages) },
                    chunker = { chunker },
                    texts = texts,
                )
            fake.embeddings(unit(0))
            fake.embeddings(unit(1), unit(2))
            keeping.add(file("a.md", "Para 00 text.", "Para 01 text."))
            assertEquals("Para 00 text.\n\nPara 01 text.", keeping.documentText("a"))
            assertEquals("only the start is read", "Para 0", keeping.documentText("a", limit = 6))
            assertEquals(
                "a limit past the end is the whole",
                "Para 00 text.\n\nPara 01 text.",
                keeping.documentText("a", 99),
            )
            assertNull("never imported", keeping.documentText("b"))

            keeping.remove("a")
            assertNull(keeping.documentText("a"))
            assertEquals("nothing is left behind", emptyList<okio.Path>(), fs.list(texts))
        }

    /** The repository keeping texts in [texts], over [files]. */
    private fun keeping(files: FileSystem, scope: CoroutineScope = this.scope) =
        LibraryRepository(files, dir, host, bge, scope, read = {
            uri,
            _,
            ->
            ReadDocument(read(uri), pages)
        }, chunker = { chunker }, texts = texts)

    private val texts = "/data/no_backup/library-texts".toPath()

    @Test fun aDocumentRemovedAsItsTextIsKeptLeavesNoTextBehind() =
        runBlocking {
            lateinit var repository: LibraryRepository
            var removal: Job? = null
            val slow =
                object : ForwardingFileSystem(fs) {
                    // the document is committed and its text is about to be written
                    override fun createDirectory(dir: Path, mustCreate: Boolean) {
                        if (dir == texts) {
                            removal =
                                scope.launch { repository.remove("a") }.also { runBlocking { letEnd(it) } }
                        }
                        super.createDirectory(dir, mustCreate)
                    }
                }
            repository = keeping(slow)
            fake.embeddings(unit(0))
            fake.embeddings(unit(1))
            repository.add(file("a.md", "Para 00 text."))
            checkNotNull(removal).join()
            assertEquals(emptyList<DocumentInfo>(), repository.documents.first())
            assertEquals("nothing is left behind", emptyList<Path>(), fs.list(texts))
        }

    @Test fun aPdfsPageCountIsKeptWithItsTextAndGoesWithIt() =
        runBlocking {
            val repository = keeping(fs)
            pages = 12
            fake.embeddings(unit(0))
            fake.embeddings(unit(1))
            repository.add(file("a.pdf", "Para 00 text."))
            assertEquals(mapOf("a" to 12), repository.pages.first())
            // the app's next start clears only what no document owns, before its first import
            val next = keeping(fs)
            pages = null
            fake.embeddings(unit(0))
            next.add(file("b.md", "Para 01 text."))
            assertEquals(mapOf("a" to 12), next.pages.first())
            next.remove("b")
            next.remove("a")
            assertEquals("nothing is left behind", emptyList<Path>(), fs.list(texts))
        }

    /** Lets a removal that waits for nothing end; one that waits for the text goes on after it. */
    private suspend fun letEnd(removal: Job) {
        withTimeoutOrNull(1_000) { removal.join() }
    }

    @Test fun aTextThatCantBeDeletedDoesntKeepItsDocument() =
        runBlocking {
            val failing =
                object : ForwardingFileSystem(fs) {
                    override fun delete(path: Path, mustExist: Boolean) {
                        if (path.parent == texts) throw IOException("the disk failed")
                        super.delete(path, mustExist)
                    }
                }
            val repository = keeping(failing)
            fake.embeddings(unit(0))
            fake.embeddings(unit(1))
            repository.add(file("a.md", "Para 00 text."))
            repository.remove("a") // a removal that throws says the document is still in the library
            assertEquals(emptyList<DocumentInfo>(), repository.documents.first())
            assertNull(repository.documentText("a"))
        }

    /** The text folder's file names after a start of the app has deleted what it can. */
    private suspend fun textsAfterAStart(files: FileSystem): List<String> {
        val starts = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        keeping(files, starts).deleteLeftoverTexts()
        // not a join, which would start it
        eventually("the start's work has ended") {
            starts.coroutineContext.job.children
                .none()
        }
        return fs.list(texts).map { it.name }
    }

    private fun textName(id: String) = id.encodeUtf8().sha256().hex() + ".txt"

    @Test fun aLeftoverTextIsDeletedAtALaterStartAndTheDocumentsOwnStay() =
        runBlocking {
            var stuck = setOf(textName("a"), textName("b"))
            val failing =
                object : ForwardingFileSystem(fs) {
                    override fun delete(path: Path, mustExist: Boolean) {
                        if (path.name in stuck) throw IOException("the disk failed")
                        super.delete(path, mustExist)
                    }
                }
            val first = keeping(failing)
            fake.embeddings(unit(0))
            for (name in listOf("a", "b", "c")) {
                fake.embeddings(unit(1))
                first.add(file("$name.md", "Para 00 text."))
            }
            first.remove("a")
            first.remove("b")
            // what a process that ended while it wrote a text leaves
            fs.write(texts / (textName("gone") + ".tmp")) { writeUtf8("half") }
            assertEquals(
                setOf(textName("a"), textName("b"), textName("c"), textName("gone") + ".tmp"),
                fs.list(texts).map { it.name }.toSet(),
            )

            stuck = setOf(textName("a"))
            assertEquals(
                "one that fails again doesn't keep the rest",
                setOf(textName("a"), textName("c")),
                textsAfterAStart(failing).toSet(),
            )
            stuck = emptySet()
            assertEquals("tried again at the next start", listOf(textName("c")), textsAfterAStart(failing))
            assertEquals("Para 00 text.", keeping(fs).documentText("c"))
        }

    @Test fun aLibraryThatCantBeReadKeepsEveryTextAndCanStillBeUsed() =
        runBlocking {
            var unreadable = true
            val failing =
                object : ForwardingFileSystem(fs) {
                    override fun source(file: Path): Source {
                        if (unreadable && file.name == "manifest.json") throw IOException("the disk failed")
                        return super.source(file)
                    }
                }
            fake.embeddings(unit(0))
            fake.embeddings(unit(1))
            keeping(fs).add(file("a.md", "Para 00 text."))
            host.release()

            assertEquals(listOf(textName("a")), textsAfterAStart(failing))
            val manifest = dir / "manifest.json"
            val stored = fs.read(manifest) { readUtf8() }
            fs.write(manifest) { writeUtf8("{") }
            assertEquals("damaged", listOf(textName("a")), textsAfterAStart(fs))
            fs.delete(manifest)
            assertEquals("not there", listOf(textName("a")), textsAfterAStart(fs))
            fs.write(manifest) { writeUtf8(stored) }

            val repository = keeping(failing)
            repository.deleteLeftoverTexts()
            unreadable = false
            fake.embeddings(unit(0))
            fake.embeddings(unit(2))
            assertEquals(LibraryActivity(), repository.add(file("b.md", "Para 01 text.")))
            assertEquals("Para 00 text.", repository.documentText("a"))
            assertEquals("Para 01 text.", repository.documentText("b"))
        }

    /** Asks for [change] while the leftover texts are looked up: until they are, it loads no model. */
    private suspend fun waitsForTheLeftovers(change: suspend (LibraryRepository) -> Unit): LibraryRepository {
        fake.embeddings(unit(0))
        fake.embeddings(unit(1))
        keeping(fs).add(file("a.md", "Para 00 text."))
        host.release()

        val looking = CompletableDeferred<Unit>()
        val held = CountDownLatch(1)
        val slow =
            object : ForwardingFileSystem(fs) {
                override fun listOrNull(dir: Path): List<Path>? {
                    if (dir == texts) {
                        looking.complete(Unit)
                        held.await()
                    }
                    return super.listOrNull(dir)
                }
            }
        val repository = keeping(slow)
        try {
            repository.deleteLeftoverTexts()
            withTimeout(PROMPTLY) { looking.await() }
            scope.launch { change(repository) }
            withTimeout(PROMPTLY) { repository.activity.first { it.work != null } }
            letAWrongActionLand()
            assertEquals(0, fake.openModels)
        } finally {
            fake.embeddings(unit(0))
            fake.embeddings(unit(1))
            held.countDown()
        }
        assertEquals(LibraryActivity(), repository.idle())
        return repository
    }

    @Test fun anImportWaitsForTheLeftoverTexts() =
        runBlocking {
            val repository = waitsForTheLeftovers { it.import(file("b.md", "Para 01 text."), "b.md") }
            assertEquals("Para 00 text.", repository.documentText("a"))
            assertEquals("Para 01 text.", repository.documentText("b"))
        }

    @Test fun aRebuildWaitsForTheLeftoverTexts() =
        runBlocking {
            val repository = waitsForTheLeftovers { it.rebuild() }
            assertEquals("Para 00 text.", repository.documentText("a"))
        }

    @Test fun eachFileThatFindsNoRoomIsAFailureAndAsksTheFitAgain() =
        runBlocking {
            fits = false
            val names = listOf("a.md", "b.md", "c.md")
            names.forEach { repository.import(file(it, "Para 00 text."), it) }
            reads.first { it == names.size }
            assertEquals(
                names.map { ImportFailure("content://files/$it", it, ImportFailure.Reason.NoMemory) },
                repository.idle().failures,
            )
            assertEquals(names.size, host.refusals.value)
            assertEquals(0, fake.openModels)
            assertEquals(emptyList<DocumentInfo>(), repository.documents.first())
        }

    @Test fun removeDropsIt() =
        runBlocking {
            fake.embeddings(unit(0))
            fake.embeddings(unit(1))
            repository.add(file("a.md", "Para 00 text."))
            fake.embeddings(unit(2))
            repository.add(file("b.md", "Para 01 text."))

            repository.remove("a")
            assertEquals(listOf("b"), repository.documents.first().map { it.id })
            fake.embeddings(unit(2))
            assertEquals(listOf("Para 01 text."), repository.search("para").map { it.text })
        }

    @Test fun searchDuringImportReturnsPromptly() =
        runBlocking {
            fake.embeddings(unit(0))
            fake.embeddings(unit(1))
            repository.add(file("a.md", "Para 00 text."))

            val before = reads.value
            holding = CompletableDeferred()
            repository.import(file("b.md", "Para 01 text."), "b.md")
            reads.first { it > before }
            fake.embeddings(unit(1)) // the query
            val hits = withTimeout(PROMPTLY) { repository.search("para") }
            assertEquals("the library as of the last commit", listOf("Para 00 text."), hits.map { it.text })

            fake.embeddings(unit(2))
            holding?.complete(Unit)
            repository.idle()
            assertEquals(listOf("a", "b"), repository.documents.first().map { it.id })
        }

    @Test fun theLibraryIsBusyWhileItIsRebuilt() =
        runBlocking {
            fake.embeddings(unit(0))
            fake.embeddings(unit(1))
            repository.add(file("a.md", "Para 00 text."))

            // the rebuild is held while it makes its chunker
            val held = CountDownLatch(1)
            val started = CompletableDeferred<Unit>()
            whenChunking = {
                started.complete(Unit)
                held.await()
            }
            val rebuilding = scope.launch { repository.rebuild() }
            try {
                withTimeout(PROMPTLY) { started.await() }
                assertEquals(LibraryWork.Rebuild(), repository.activity.value.work)
                for ((what, call) in listOf<Pair<String, suspend () -> Unit>>(
                    "a second rebuild" to { repository.rebuild() },
                    "a search" to { repository.search("para") },
                    "a removal" to { repository.remove("a") },
                )) {
                    try {
                        withTimeout(PROMPTLY) { call() }
                        fail("$what ran during the rebuild")
                    } catch (_: LibraryBusy) {
                        // refused at once
                    }
                }
            } finally {
                fake.embeddings(unit(0)) // the rebuilt library's probe
                fake.embeddings(unit(1))
                held.countDown()
            }
            rebuilding.join()
            assertEquals(LibraryActivity(), repository.activity.value)
            assertEquals(listOf("a"), repository.documents.first().map { it.id })
        }

    @Test fun idleReleaseAlsoDropsTheIndex() =
        runBlocking {
            val quick =
                EmbedderHost(
                    fake.llamaBro,
                    source = { ModelSource.file("/fake/${it.repo}.gguf") },
                    policy = { DevicePolicy.Auto },
                    estimate = { _, _, _ -> EmbedderEstimate(true, needBytes = 90_000_000, budgetBytes = null) },
                    beside = { null },
                    scope = scope,
                    idleMillis = 50,
                )
            val idling =
                LibraryRepository(fs, dir, quick, bge, scope, read = {
                    uri,
                    _,
                    ->
                    ReadDocument(read(uri), pages)
                }, chunker = { chunker })
            try {
                fake.embeddings(unit(0))
                fake.embeddings(unit(1))
                idling.add(file("a.md", "Para 00 text."))
                val first = idling.leased { it }
                assertTrue(idling.holdsIndex)

                withTimeout(PROMPTLY) { quick.loaded.first { it == null } }
                assertFalse("the index went with the embedder", idling.holdsIndex)
                try {
                    first.documents()
                    fail("the library outlived the embedder's release")
                } catch (_: IllegalStateException) {
                    // closed
                }

                fake.embeddings(unit(0)) // it opens again on the next use: the probe
                fake.embeddings(unit(1))
                assertEquals(listOf("Para 00 text."), idling.search("para").map { it.text })
                assertTrue(idling.holdsIndex)
            } finally {
                quick.release()
            }
        }

    @Test fun mismatchOffersRebuild() =
        runBlocking {
            // a library another embedder built: vectors of 3 floats, where the one on the phone gives 4
            val other = fake.llamaBro.loadModel(ModelSource.file("/fake/old.gguf")) { task = ModelTask.Embedding() }
            fake.embeddings(unit(0, dims = 3))
            Library.open(fs, dir, other, EmbeddingFormat.None, chunker).apply {
                fake.embeddings(unit(1, dims = 3), unit(2, dims = 3))
                add(Document("a", "Handbook", "Para 00 text.\n\nPara 01 text.", "a.md")).toList()
                close()
            }
            other.close()
            assertNull(repository.mismatch.value)

            fake.embeddings(unit(0)) // the probe sees 4 dimensions
            val refused = repository.add(file("b.md", "Para 02 text.")).failures.single()
            assertEquals(ImportFailure.Reason.NeedsRebuild, refused.reason)
            val mismatch = repository.mismatch.value ?: error("no mismatch")
            assertEquals("BGE Small", mismatch.wanted)
            // nothing was deleted: the document is still listed
            assertEquals(listOf("a"), repository.documents.first().map { it.id })

            fake.embeddings(unit(0)) // the rebuilt library's probe
            fake.embeddings(unit(1), unit(2))
            repository.rebuild()
            assertNull(repository.mismatch.value)
            assertEquals(listOf(DocumentInfo("a", "Handbook", "a.md", 2)), repository.documents.first())
            fake.embeddings(unit(0)) // the rebuilt library opens on the next import
            fake.embeddings(unit(3))
            repository.add(file("b.md", "Para 02 text."))
            assertEquals(listOf("a", "b"), repository.documents.first().map { it.id })
        }

    private companion object {
        /** Far longer than a search over a few passages takes, far shorter than an import's wait. */
        const val PROMPTLY = 5_000L
    }
}
