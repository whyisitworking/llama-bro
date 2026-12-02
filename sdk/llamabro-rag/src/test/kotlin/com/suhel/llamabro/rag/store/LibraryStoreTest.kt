package com.suhel.llamabro.rag.store

import com.suhel.llamabro.Normalization
import com.suhel.llamabro.Pooling
import com.suhel.llamabro.rag.Chunk
import com.suhel.llamabro.rag.EmbedderIdentity
import com.suhel.llamabro.rag.EmbeddingFormat
import com.suhel.llamabro.rag.IndexMismatch
import kotlinx.coroutines.runBlocking
import okio.Buffer
import okio.FileSystem
import okio.ForwardingSource
import okio.IOException
import okio.Path
import okio.Path.Companion.toPath
import okio.Source
import okio.buffer
import okio.fakefilesystem.FakeFileSystem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import kotlin.math.abs
import kotlin.math.sqrt
import kotlin.random.Random

class LibraryStoreTest {
    private val dims = 8
    private val identity =
        EmbedderIdentity(
            modelName = "bge-small-en-v1.5",
            fileBytes = 66_000_000,
            dimensions = dims,
            pooling = "cls",
            normalization = "euclidean",
            format = EmbeddingFormat.None,
        )
    private val dir: Path = "/library".toPath()
    private val fake = FakeFileSystem()
    private val random = Random(11)

    private fun unit(size: Int = dims): FloatArray {
        val v = FloatArray(size) { random.nextFloat() * 2 - 1 }
        val norm = sqrt(v.fold(0f) { s, x -> s + x * x })
        return FloatArray(size) { v[it] / norm }
    }

    private fun chunks(documentId: String, count: Int): List<Chunk> =
        List(
            count,
        ) { i -> Chunk(documentId, i, "$documentId text $i", i * 10, i * 10 + 9, listOf("H", "$documentId-$i")) }

    private fun store(fs: FileSystem = fake): LibraryStore =
        runBlocking { LibraryStore(fs, dir).apply { open(identity) } }

    private fun LibraryStore.add(documentId: String, rows: Int = 2) =
        runBlocking {
            commit(
                documentId,
                "Title $documentId",
                "file://$documentId",
                chunks(documentId, rows),
                List(rows) { unit() },
            )
        }

    private data class Snapshot(
        val documents: List<StoredDocument>,
        val rows: List<Pair<Chunk, Boolean>>,
        val nearest: List<Pair<Int, Float>>,
    )

    private val probe = Random(3).let { r -> FloatArray(dims) { r.nextFloat() - 0.5f } }

    private fun LibraryStore.snapshot(): Snapshot =
        Snapshot(
            documents,
            List(rowCount) { chunk(it) to isLive(it) },
            runBlocking { vectors.nearest(probe, rowCount + 1) },
        )

    @Test
    fun commitThenReopenReadsTheSame() {
        val store = store()
        store.add("a", rows = 3)
        store.add("b", rows = 2)
        val before = store.snapshot()

        val reopened = store()
        assertEquals(before, reopened.snapshot())
        assertEquals(listOf("a", "b"), reopened.documents.map { it.id })
        assertEquals(StoredDocument("b", "Title b", "file://b", firstRow = 3, rowCount = 2), reopened.documents[1])
        assertEquals(chunks("a", 3)[2], reopened.chunk(2))
        assertEquals(5L * dims * 2, fake.metadata(dir / "vectors.f16").size)
    }

    @Test
    fun anEmptyLibraryOpensAndReopens() {
        store()
        val reopened = store()
        assertEquals(0, reopened.rowCount)
        assertEquals(emptyList<Pair<Int, Float>>(), runBlocking { reopened.vectors.nearest(probe, 5) })
    }

    @Test
    fun crashBetweenWritesKeepsLastGoodIndex() {
        for (target in listOf("vectors.f16", "chunks.jsonl", "manifest.json.tmp", "manifest.json")) {
            val fs = FakeFileSystem()
            val crashing = CrashingFileSystem(fs)
            val store = runBlocking { LibraryStore(crashing, dir).apply { open(identity) } }
            store.add("a", rows = 3)
            val before = store.snapshot()

            crashing.crashAt = target
            try {
                store.add("b", rows = 4)
                fail("the commit should have crashed at $target")
            } catch (expected: IOException) {
                assertTrue(crashing.crashed)
            }
            // which state the files hold is known only by reading them again
            try {
                store.add("d")
                fail("a store whose write failed wrote again")
            } catch (expected: IllegalStateException) {
            }

            val reopened = store(fs)
            assertEquals("after a crash at $target", before, reopened.snapshot())
            assertFalse(fs.list(dir).any { it.name.endsWith(".tmp") })

            // the next commit cuts off what the crash left half-written
            reopened.add("c", rows = 2)
            val after = store(fs)
            assertEquals(listOf("a", "c"), after.documents.map { it.id })
            assertEquals(chunks("c", 2), listOf(after.chunk(3), after.chunk(4)))
            assertEquals(5L * dims * 2, fs.metadata(dir / "vectors.f16").size)
            assertEquals(5, fs.read(dir / "chunks.jsonl") { readUtf8() }.lines().count { it.isNotEmpty() })
        }
    }

    @Test
    fun crashDuringRemoveKeepsTheDocument() {
        // a removal is one compaction: before its new manifest is committed the document stays (the crashes after it,
        // which roll forward, are crashDuringCompactionKeepsAnIndex's)
        for (target in listOf("vectors.f16.tmp", "chunks.jsonl.tmp", "manifest.next.tmp")) {
            val fs = FakeFileSystem()
            val crashing = CrashingFileSystem(fs)
            val store = runBlocking { LibraryStore(crashing, dir).apply { open(identity) } }
            ('a'..'i').forEach { store.add(it.toString()) }
            store.runRemove("a")
            val before = store.snapshot()

            crashing.crashAt = target
            try {
                store.runRemove("b")
                fail("the remove should have crashed at $target")
            } catch (expected: IOException) {
                assertTrue(crashing.crashed)
            }
            assertEquals("after a crash at $target", before, store(fs).snapshot())
        }
    }

    @Test
    fun crashDuringCompactionKeepsAnIndex() {
        // before the new manifest is in place the old index stands; after it, opening finishes the compaction
        val targets = listOf("vectors.f16.tmp", "chunks.jsonl.tmp", "manifest.next.tmp", "manifest.next")
        val rollsForward = listOf("vectors.f16", "chunks.jsonl", "manifest.json")
        for (target in targets + rollsForward) {
            val fs = FakeFileSystem()
            val crashing = CrashingFileSystem(fs)
            val store = runBlocking { LibraryStore(crashing, dir).apply { open(identity) } }
            listOf("a", "b", "c", "d").forEach { store.add(it) }
            store.runRemove("a")
            val removedA = store.snapshot()
            val liveChunks = removedA.rows.filter { it.second }.map { it.first }

            crashing.crashAt = target
            try {
                store.runRemove("b") // passes a quarter: compacts
                fail("the compaction should have crashed at $target")
            } catch (expected: IOException) {
                assertTrue(crashing.crashed)
            }

            val reopened = store(fs)
            assertFalse(fs.list(dir).any { it.name.endsWith(".tmp") || it.name.startsWith("manifest.next") })
            if (target in rollsForward) {
                assertEquals("after a crash at $target", listOf("c", "d"), reopened.documents.map { it.id })
                assertEquals(4, reopened.rowCount)
                assertEquals(liveChunks.drop(2), List(4) { reopened.chunk(it) })
            } else {
                assertEquals("after a crash at $target", removedA, reopened.snapshot())
            }
            assertEquals(reopened.snapshot(), store(fs).snapshot())
        }
    }

    @Test
    fun strayTempFilesAreDeletedOnOpen() {
        store().add("a")
        fake.write(dir / "vectors.f16.tmp") { writeUtf8("junk") }
        fake.write(dir / "manifest.json.tmp") { writeUtf8("junk") }
        val reopened = store()
        assertEquals(listOf("a"), reopened.documents.map { it.id })
        assertFalse(fake.list(dir).any { it.name.endsWith(".tmp") })
    }

    @Test
    fun otherEmbedderIsIndexMismatch() {
        store().add("a")
        val others =
            listOf(
                identity.copy(modelName = "nomic-embed-text-v1.5"),
                identity.copy(fileBytes = 34_000_000),
                identity.copy(dimensions = 384),
                identity.copy(pooling = "mean"),
                identity.copy(normalization = "none"),
                identity.copy(format = EmbeddingFormat("search_query: ", "search_document: ")),
            )
        for (other in others) {
            assertNotEquals(identity, other)
            try {
                runBlocking { LibraryStore(fake, dir).open(other) }
                fail("$other opened an index built by $identity")
            } catch (mismatch: IndexMismatch) {
                assertEquals(identity, mismatch.built)
                assertEquals(other, mismatch.wanted)
                assertTrue(mismatch.message.orEmpty(), mismatch.message.orEmpty().isNotBlank())
            }
        }
        // the refusal changed nothing
        assertEquals(listOf("a"), store().documents.map { it.id })
    }

    @Test
    fun removeErasesTheDocumentFromTheFiles() {
        val store = store()
        listOf("a", "b", "c", "d").forEach { store.add(it) }
        val keptNearest = runBlocking { store.vectors.nearest(probe, 8) }.filter { it.first !in 2..3 }
        store.runRemove("b")

        // one document of four: the files are rewritten without it at once, however little it held
        assertEquals(6, store.rowCount)
        assertEquals(listOf("a", "c", "d"), store.documents.map { it.id })
        assertEquals(List(6) { true }, List(6) { store.isLive(it) })
        assertEquals(
            keptNearest.map { (row, d) -> (if (row > 3) row - 2 else row) to d },
            runBlocking {
                store.vectors.nearest(probe, 8)
            },
        )
        assertFalse(
            "its text is gone from the files",
            fake.read(dir / "chunks.jsonl") { readUtf8() }.contains("b text"),
        )
        assertEquals(6L * dims * 2, fake.metadata(dir / "vectors.f16").size)
        assertFalse(fake.exists(dir / "deleted"))
        assertEquals(store.snapshot(), store().snapshot())

        store.runRemove("nothing")
        assertEquals(store.snapshot(), store().snapshot())
    }

    @Test
    fun removingDocumentsRenumbersTheRest() {
        val store = store()
        listOf("a", "b", "c", "d").forEach { store.add(it) }
        val kept = (4 until 8).map { store.chunk(it) }
        val keptNearest = runBlocking { store.vectors.nearest(probe, 8) }.filter { it.first >= 4 }
        store.runRemove("a")
        store.runRemove("b")

        assertEquals(4, store.rowCount)
        assertEquals(List(4) { true }, List(4) { store.isLive(it) })
        assertEquals(kept, List(4) { store.chunk(it) })
        assertEquals(
            listOf(StoredDocument("c", "Title c", "file://c", 0, 2), StoredDocument("d", "Title d", "file://d", 2, 2)),
            store.documents,
        )
        assertEquals(keptNearest.map { it.first - 4 to it.second }, runBlocking { store.vectors.nearest(probe, 8) })
        assertEquals(4L * dims * 2, fake.metadata(dir / "vectors.f16").size)
        assertEquals(store.snapshot(), store().snapshot())

        store.add("e")
        assertEquals(listOf("c", "d", "e"), store().documents.map { it.id })
    }

    @Test
    fun openAndCompactionNeverHoldTheIndexTwice() {
        val segment = FlatVectors.SEGMENT_ROWS
        val store = store()
        // 2.5 segments in five documents
        repeat(5) { d -> store.add("d$d", rows = segment / 2) }
        val reopened = store()
        val loaded = reopened.vectors as FlatVectors
        // open reads straight into three segments: no array of the whole index beside them
        assertEquals(3, loaded.segmentsAllocated)
        assertEquals(3L * segment * dims, loaded.capacity)

        val before = reopened.snapshot()
        reopened.runRemove("d0")
        reopened.runRemove("d1") // two of five documents: past a quarter, compacts
        assertEquals(3 * segment / 2, reopened.rowCount)
        // compaction moved rows down in place, allocating nothing, and let the emptied segment go
        assertEquals(3, loaded.segmentsAllocated)
        assertEquals(2L * segment * dims, loaded.capacity)
        val keptRows = before.rows.drop(segment)
        assertEquals(keptRows.map { it.first }, List(reopened.rowCount) { reopened.chunk(it) })
        val keptNearest = before.nearest.filter { it.first >= segment }.map { it.first - segment to it.second }
        assertEquals(keptNearest, runBlocking { reopened.vectors.nearest(probe, reopened.rowCount + 1) })
        assertEquals(reopened.snapshot(), store().snapshot())
    }

    @Test
    fun recommitReplacesTheDocument() {
        val store = store()
        store.add("a")
        store.add("b")
        store.add("a", rows = 3)
        assertEquals(listOf("b", "a"), store.documents.map { it.id })
        assertEquals(
            chunks("a", 3),
            store.documents.last().let { d ->
                List(d.rowCount) { store.chunk(d.firstRow + it) }
            },
        )
        assertEquals(store.snapshot(), store().snapshot())
    }

    @Test
    fun crashDuringReplaceLeavesOneVersion() {
        // the new rows and the old ones' tombstone are committed by one manifest write: a crash before it keeps the old
        val targets =
            listOf("vectors.f16", "chunks.jsonl", "deleted.tmp", "deleted", "manifest.json.tmp", "manifest.json")
        for (target in targets) {
            val fs = FakeFileSystem()
            val crashing = CrashingFileSystem(fs)
            val store = runBlocking { LibraryStore(crashing, dir).apply { open(identity) } }
            store.add("a", rows = 3)
            // three tombstoned rows of nineteen stay under a quarter: no compaction
            ('b'..'h').forEach { store.add(it.toString()) }
            val before = store.snapshot()

            crashing.crashAt = target
            try {
                store.add("a", rows = 2)
                fail("the replace should have crashed at $target")
            } catch (expected: IOException) {
            }
            val reopened = store(fs)
            assertEquals("after a crash at $target", before, reopened.snapshot())

            reopened.add("a", rows = 2)
            val after = store(fs)
            assertEquals(1, after.documents.count { it.id == "a" })
            assertEquals(2, after.documents.last().rowCount)
            assertEquals(16, (0 until after.rowCount).count { after.isLive(it) })
        }
    }

    @Test
    fun commitChecksItsInput() {
        val store = store()
        for (bad in listOf(listOf(unit()), listOf(unit(), unit(dims + 1)))) {
            try {
                runBlocking { store.commit("a", "A", null, chunks("a", 2), bad) }
                fail("committed $bad")
            } catch (expected: IllegalArgumentException) {
            }
        }
        assertEquals(0, store.rowCount)
    }

    @Test
    fun nearestIsExactCosine() {
        val store = store()
        val all = mutableListOf<FloatArray>()
        repeat(10) { d ->
            val vectors = List(5) { unit() }
            all += vectors
            runBlocking { store.commit("d$d", "D$d", null, chunks("d$d", 5), vectors) }
        }
        val query = unit()
        val found = runBlocking { store.vectors.nearest(query, 7) }

        val halves = all.map { v -> FloatArray(dims) { Float16.toFloat(Float16.fromFloat(v[it])) } }
        val expected =
            halves
                .mapIndexed { row, v -> row to v.indices.fold(0f) { s, i -> s + v[i] * query[i] } }
                .sortedWith(compareByDescending<Pair<Int, Float>> { it.second }.thenBy { it.first })
                .take(7)
        assertEquals(expected, found)
        for ((row, score) in found) {
            val exact = all[row].indices.fold(0.0) { s, i -> s + all[row][i].toDouble() * query[i] }
            assertTrue(abs(exact - score) < 2e-3)
        }
    }

    @Test
    fun nearestBreaksTiesByLowerRowAndSkipsTombstones() {
        val crashing = CrashingFileSystem(FakeFileSystem())
        val store = runBlocking { LibraryStore(crashing, dir).apply { open(identity) } }
        val same = unit()
        runBlocking {
            store.commit("a", "A", null, chunks("a", 2), listOf(same, same))
            store.commit("b", "B", null, chunks("b", 2), listOf(same, same))
            store.commit("c", "C", null, chunks("c", 4), List(4) { unit() })
            // a's replacement is committed and the erasure of its old rows fails: until the next open they are
            // tombstones, which a search skips
            crashing.crashAt = "vectors.f16.tmp"
            store.commit("a", "A", null, chunks("a", 2), List(2) { unit() })
        }
        assertTrue(crashing.crashed)
        val found = runBlocking { store.vectors.nearest(same, 2) }
        assertEquals(listOf(2, 3), found.map { it.first })
        assertEquals(emptyList<Pair<Int, Float>>(), runBlocking { store.vectors.nearest(same, 0) })
    }

    @Test
    fun identityReadsTheEmbedder() {
        val built =
            embedderIdentity(
                name = "bge-small-en-v1.5",
                description = "bert 33M F16",
                sizeBytes = 66_000_000,
                dimensions = 384,
                pooling = Pooling.ModelDefault,
                modelPooling = "2",
                normalization = Normalization.Euclidean,
                format = EmbeddingFormat.None,
            )
        assertEquals(
            EmbedderIdentity("bge-small-en-v1.5", 66_000_000, 384, "cls", "euclidean", EmbeddingFormat.None),
            built,
        )
        val chosen =
            embedderIdentity(
                null,
                "bert 33M F16",
                1,
                2,
                Pooling.Mean,
                "2",
                Normalization.PNorm(3),
                EmbeddingFormat.None,
            )
        assertEquals(EmbedderIdentity("bert 33M F16", 1, 2, "mean", "p3", EmbeddingFormat.None), chosen)
    }

    @Test
    fun chunksAreReadALineAtATime() {
        val store = store()
        val rows = 2_000
        runBlocking { store.commit("a", "A", null, chunks("a", rows), List(rows) { unit() }) }
        val bytes = fake.metadata(dir / "chunks.jsonl").size ?: error("no size")
        assertTrue("$bytes bytes: many segments", bytes > 8 * SEGMENT)

        val counting = CountingSource(fake.source(dir / "chunks.jsonl"))
        val reader = ChunkRows(counting.buffer(), bytes)
        assertEquals(chunks("a", rows)[0], reader.next())
        // a row costs a line and what the buffer reads ahead, not the whole file in one String and its split copy
        assertTrue("${counting.pulled} of $bytes bytes read for one row", counting.pulled <= 2 * SEGMENT)
        assertTrue(reader.skip())
        assertEquals(chunks("a", rows)[2], reader.next())
        val rest = generateSequence { reader.next() }.toList()
        assertEquals(chunks("a", rows).drop(3), rest)
        assertNull(reader.next())
        assertFalse(reader.skip())
    }

    @Test
    fun aRowCutShortIsAnError() {
        val line = "{\"documentId\":\"a\"}"
        val reader = ChunkRows(Buffer().writeUtf8(line), line.length.toLong())
        try {
            reader.next()
            fail("a row with no line end was read")
        } catch (_: IOException) {
            // the manifest counts bytes past the last line's end
        }
    }

    @Test
    fun aReplacedDocumentsOldTextIsErased() {
        val store = store()
        store.add("a", rows = 3)
        store.add("b")
        runBlocking {
            store.commit("a", "A", null, List(2) { Chunk("a", it, "new $it", 0, 1, emptyList()) }, List(2) { unit() })
        }
        assertEquals(4, store.rowCount)
        assertEquals(List(4) { true }, List(4) { store.isLive(it) })
        assertFalse(fake.read(dir / "chunks.jsonl") { readUtf8() }.contains("a text"))
        assertEquals(store.snapshot(), store().snapshot())
    }

    @Test
    fun anOpenErasesWhatTombstonesStillKeep() {
        // a library whose erasure failed after a replace (or one written before removals erased) holds old rows
        val crashing = CrashingFileSystem(fake)
        val store = runBlocking { LibraryStore(crashing, dir).apply { open(identity) } }
        store.add("a", rows = 3)
        store.add("b")
        crashing.crashAt = "vectors.f16.tmp"
        store.add("a", rows = 2)
        assertTrue(crashing.crashed)
        assertTrue(store.needsReopen)
        assertTrue(fake.read(dir / "chunks.jsonl") { readUtf8() }.contains("a text 2"))

        val reopened = store()
        assertEquals(listOf("b", "a"), reopened.documents.map { it.id })
        assertEquals(4, reopened.rowCount)
        assertFalse(reopened.needsReopen)
        assertFalse(fake.read(dir / "chunks.jsonl") { readUtf8() }.contains("a text 2"))
        assertFalse(fake.exists(dir / "deleted"))
    }

    @Test
    fun anOpenWhoseErasureFailsStillReadsTheLibrary() {
        val crashing = CrashingFileSystem(fake)
        val store = runBlocking { LibraryStore(crashing, dir).apply { open(identity) } }
        store.add("a", rows = 3)
        store.add("b")
        crashing.crashAt = "vectors.f16.tmp"
        store.add("a", rows = 2)
        crashing.recover()

        crashing.crashAt = "chunks.jsonl.tmp"
        val reopened = runBlocking { LibraryStore(crashing, dir).apply { open(identity) } }
        assertTrue(crashing.crashed)
        assertEquals(listOf("b", "a"), reopened.documents.map { it.id })
        assertTrue("the old rows are skipped", (0 until 3).none { reopened.isLive(it) })
        assertTrue("a write waits for another open", reopened.needsReopen)
        crashing.recover()
        assertEquals(4, store().rowCount)
    }

    @Test
    fun passagesAreReadPerDocumentWithoutTheIndex() {
        val store = store()
        store.add("a", rows = 3)
        store.add("b", rows = 1)
        store.add("c", rows = 4)
        store.runRemove("b")
        store.add("a", rows = 2) // replaced: it moves to the end, and its first rows are erased

        val passages = LibraryStore(fake, dir).passages() ?: error("no library")
        passages.use {
            assertEquals(listOf("c", "a"), it.documents.map { d -> d.id })
            assertEquals(chunks("c", 4), it.read(it.documents[0]))
            assertEquals(chunks("a", 2), it.read(it.documents[1]))
        }
        assertNull(LibraryStore(fake, "/nothing".toPath()).passages())
    }

    private class CountingSource(source: Source) : ForwardingSource(source) {
        var pulled = 0L

        override fun read(sink: Buffer, byteCount: Long): Long {
            val read = super.read(sink, byteCount)
            if (read > 0) pulled += read
            return read
        }
    }

    private fun LibraryStore.runRemove(documentId: String) = runBlocking { remove(documentId) }

    private companion object {
        const val SEGMENT = 8_192
    }
}
