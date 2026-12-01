package com.suhel.llamabro.demo.library

import androidx.test.ext.junit.runners.AndroidJUnit4
import com.suhel.llamabro.demo.library.LibraryWork.Import.Stop
import com.suhel.llamabro.rag.IngestProgress
import com.suhel.llamabro.rag.IngestProgress.Chunked
import com.suhel.llamabro.rag.IngestProgress.Embedded
import com.suhel.llamabro.rag.IngestProgress.Saved
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import org.junit.runner.RunWith
import java.util.Collections
import java.util.concurrent.ConcurrentHashMap

/** The library's queue, with each import's steps sent by the test. */
@RunWith(AndroidJUnit4::class)
class LibraryWorkerTest {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val steps = ConcurrentHashMap<String, Channel<IngestProgress>>()
    private val started = Collections.synchronizedList(mutableListOf<String>())
    private val committed = MutableStateFlow(emptyList<String>())

    private val a = QueuedFile("a", "a.md")
    private val b = QueuedFile("b", "b.md")
    private val c = QueuedFile("c", "c.md")

    private val worker = LibraryWorker(scope) { file, _ -> add(file) }

    @After fun stop() = scope.cancel()

    private fun steps(file: QueuedFile) = steps.getOrPut(file.id) { Channel(Channel.UNLIMITED) }

    // as the library does: the commit follows the last batch's step at once
    private fun add(file: QueuedFile): Flow<IngestProgress> =
        flow {
            started += file.id
            steps(file).receiveAsFlow().collect { step ->
                emit(step)
                if (step is Embedded && step.done == step.of) committed.update { it + file.id }
            }
        }

    private fun finish(file: QueuedFile) {
        listOf(Chunked(1), Embedded(1, 1), Saved).forEach { steps(file).trySend(it) }
        steps(file).close()
    }

    private suspend fun until(state: (LibraryActivity) -> Boolean): LibraryActivity =
        withTimeout(LIMIT_MILLIS) { worker.activity.first(state) }

    private suspend fun untilIdle() = until { it.work == null && it.waiting.isEmpty() }

    // the commit first: a state that ends as it began may not be seen to have changed
    private suspend fun untilCommitted(file: QueuedFile) {
        withTimeout(LIMIT_MILLIS) { committed.first { file.id in it } }
        untilIdle()
    }

    private fun running(file: QueuedFile): (LibraryActivity) -> Boolean =
        { (it.work as? LibraryWork.Import)?.file == file }

    private fun test(block: suspend CoroutineScope.() -> Unit) = runBlocking { block() }

    @Test fun filesRunOneAtATimeInTheOrderTheyWereAdded() =
        test {
            listOf(a, b, c).forEach(worker::import)
            val first = until { it.waiting.size == 2 }
            assertEquals(LibraryActivity(LibraryWork.Import(a), listOf(b, c)), first)
            assertEquals(listOf("a"), started.toList())

            listOf(a, b, c).forEach(::finish)
            untilIdle()
            assertEquals(listOf("a", "b", "c"), committed.value)
        }

    @Test fun filesNeverWaitBehindNothing() =
        test {
            val seen = Collections.synchronizedList(mutableListOf<LibraryActivity>())
            val watching = launch(Dispatchers.Unconfined) { worker.activity.collect { seen += it } }
            listOf(a, b, c).forEach { finish(it) }
            listOf(a, b, c).forEach(worker::import)
            untilCommitted(c)
            watching.cancel()
            assertFalse(seen.any { it.work == null && it.waiting.isNotEmpty() })
        }

    @Test fun aFileRunningOrWaitingIsNotAddedAgain() =
        test {
            listOf(a, b, a, b, c).forEach(worker::import)
            assertEquals(listOf(b, c), until { c in it.waiting }.waiting)
        }

    @Test fun aWaitingFileTakenOutNeverStarts() =
        test {
            listOf(a, b, c).forEach(worker::import)
            worker.cancel("b")
            until { it.waiting == listOf(c) }
            listOf(a, c).forEach(::finish)
            untilIdle()
            assertEquals(listOf("a", "c"), started.toList())
        }

    @Test fun aStopEndsTheImportWithNothingCommittedAndNoFailureAndTheNextRuns() =
        test {
            listOf(a, b).forEach(worker::import)
            steps(a).send(Chunked(2))
            until { it.work?.step == Chunked(2) }
            worker.cancel("a")
            finish(b)
            assertEquals(LibraryActivity(), untilIdle())
            assertEquals(listOf("b"), committed.value)
        }

    @Test fun aStopAskedBeforeTheLastBatchIsRecordedWins() =
        test {
            // the last batch is embedded without noticing the stop, as a native call that can't be interrupted is
            val embedded = MutableSharedFlow<IngestProgress>(replay = 1)
            var saved = false
            val worker =
                LibraryWorker(scope) { _, _ ->
                    flow {
                        emit(Chunked(1))
                        val last =
                            withContext(NonCancellable) { embedded.first() }
                        emit(last)
                        saved = true
                    }
                }
            worker.import(a)
            withTimeout(LIMIT_MILLIS) { worker.activity.first { it.work?.step == Chunked(1) } }
            worker.cancel("a")
            withTimeout(LIMIT_MILLIS) {
                worker.activity.first { (it.work as? LibraryWork.Import)?.stop == Stop.Asked }
            }
            embedded.emit(Embedded(1, 1))
            assertEquals(
                LibraryActivity(),
                withTimeout(LIMIT_MILLIS) { worker.activity.first { it.work == null } },
            )
            assertFalse("it was committed after its stop was accepted", saved)
        }

    @Test fun aStopAfterTheLastBatchIsRefused() =
        test {
            worker.import(a)
            steps(a).send(Embedded(1, 1))
            until { (it.work as? LibraryWork.Import)?.stop == Stop.TooLate }
            worker.cancel("a")
            // after the stop in the queue, so it has been decided once this shows
            worker.import(b)
            val after = until { b in it.waiting }
            assertEquals(Stop.TooLate, (after.work as LibraryWork.Import).stop)
            finish(b)
            steps(a).close()
            untilIdle()
            assertEquals(listOf("a", "b"), committed.value)
        }

    @Test fun aStopSentAsAnImportIsPublishedStillEndsItAndTheQueueGoesOn() =
        test {
            var sent = false
            val watching =
                launch(Dispatchers.Unconfined) {
                    worker.activity.collect {
                        if (!sent && running(a)(it)) {
                            sent = true
                            worker.cancel("a")
                        }
                    }
                }
            listOf(a, b).forEach(worker::import)
            finish(b)
            untilCommitted(b)
            watching.cancel()
            assertTrue(sent)
            assertEquals(listOf("b"), committed.value)
        }

    @Test fun aFailureIsListedTheNextFileRunsAndAddingTheFileAgainClearsIt() =
        test {
            steps(a).close(ImportRefused(ImportRefused.Reason.NoText))
            finish(b)
            listOf(a, b).forEach(worker::import)
            untilCommitted(b)
            val failure = ImportFailure("a", "a.md", ImportFailure.Reason.NoText)
            assertEquals(listOf(failure), worker.activity.value.failures)

            steps.remove("a")
            worker.import(a)
            assertEquals(emptyList<ImportFailure>(), until(running(a)).failures)
        }

    @Test fun aFailureStaysUntilItIsDismissed() =
        test {
            steps(a).close(IllegalStateException("no such file"))
            worker.import(a)
            until { it.failures.singleOrNull()?.reason == ImportFailure.Reason.Other }
            worker.dismiss("a")
            assertEquals(LibraryActivity(), until { it.failures.isEmpty() && it.work == null })
        }

    @Test fun aRebuildRunsAloneAndIsTheWorkUntilItEnds() =
        test {
            val rebuild = Channel<IngestProgress>(Channel.UNLIMITED)
            val rebuilding = launch { worker.rebuild(flow { emitAll(rebuild.receiveAsFlow()) }) }
            rebuild.send(Chunked(3))
            until { it.work == LibraryWork.Rebuild(Chunked(3)) }
            refused { worker.rebuild(flow { }) }
            worker.import(a)
            until { it.failures == listOf(ImportFailure("a", "a.md", ImportFailure.Reason.RebuildRunning)) }
            assertEquals(emptyList<String>(), started.toList())

            rebuild.close()
            rebuilding.join()
            finish(b)
            worker.import(b)
            untilCommitted(b)
        }

    @Test fun aRebuildIsRefusedDuringAnImportAndACancelledOneLeavesNothingBehind() =
        test {
            val rebuilding = launch { worker.rebuild(flow { awaitCancellation() }) }
            until { it.work is LibraryWork.Rebuild }
            rebuilding.cancel()
            rebuilding.join()
            assertEquals(LibraryActivity(), worker.activity.value)

            worker.import(a)
            until(running(a))
            refused { worker.rebuild(flow { }) }
        }

    private suspend fun refused(block: suspend () -> Unit) {
        try {
            block()
        } catch (_: LibraryBusy) {
            return
        }
        fail("it ran")
    }

    private companion object {
        const val LIMIT_MILLIS = 5_000L
    }
}
