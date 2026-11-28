package com.suhel.llamabro.rag

import com.suhel.llamabro.ModelSource
import com.suhel.llamabro.ModelTask
import com.suhel.llamabro.rag.store.LibraryStore
import com.suhel.llamabro.testing.FakeLlamaBro
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import okio.FileSystem
import okio.ForwardingFileSystem
import okio.Path
import okio.Path.Companion.toPath
import okio.fakefilesystem.FakeFileSystem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

class LibraryCloseTest {
    private val dir = "/library".toPath()
    private val fs = FakeFileSystem()
    private val fake = FakeLlamaBro()

    /** Holds the manifest's move, the moment a commit takes effect, until [release] opens. */
    private class GatedFileSystem(delegate: FileSystem) : ForwardingFileSystem(delegate) {
        @Volatile var armed = false
        val entered = CountDownLatch(1)
        val release = CountDownLatch(1)

        override fun atomicMove(source: Path, target: Path) {
            if (armed && target.name == "manifest.json" && entered.count > 0) {
                entered.countDown()
                release.await()
            }
            super.atomicMove(source, target)
        }
    }

    @Test
    fun closeAndJoinWaitsForACommitInProgress() =
        runBlocking {
            val gated = GatedFileSystem(fs)
            val model = fake.llamaBro.loadModel(ModelSource.file("/e.gguf")) { task = ModelTask.Embedding() }
            fake.embeddings(floatArrayOf(1f, 0f, 0f, 0f)) // open embeds one text to learn the vectors' length
            val library = Library.open(gated, dir, model, EmbeddingFormat.None, Chunker(maxTokens = 8, overlap = 0f))
            fake.embeddings(floatArrayOf(0f, 1f, 0f, 0f))
            gated.armed = true

            // the commit is held at its manifest, with the mutex taken
            val adding = launch(Dispatchers.Default) { library.add(Document("a", "Ta", "Para 00 text.")).toList() }
            assertTrue(gated.entered.await(10, TimeUnit.SECONDS))
            // UNDISPATCHED: it runs to its first suspension here, and without the mutex there is none, so it would finish
            val joined =
                async(start = CoroutineStart.UNDISPATCHED) {
                    library.closeAndJoin()
                    LibraryStore(fs, dir).apply { open(library.identity) }.documents.map { it.id }
                }
            try {
                assertFalse("closeAndJoin returned while a commit was writing", joined.isCompleted)
            } finally {
                gated.release.countDown() // also on a failure, so the commit ends and the test fails instead of hanging
            }
            // the folder was read after the join, so it holds the commit that was in progress
            assertEquals(listOf("a"), withTimeout(10_000) { joined.await() })
            adding.join()

            try {
                library.documents()
                fail("a closed library should refuse calls")
            } catch (expected: IllegalStateException) {
            }
        }
}
