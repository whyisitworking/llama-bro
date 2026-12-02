package com.suhel.llamabro.demo.chat

import com.suhel.llamabro.Endpoint
import com.suhel.llamabro.LlamaBroException
import com.suhel.llamabro.Model
import com.suhel.llamabro.ModelSource
import com.suhel.llamabro.demo.data.settings.LoadConfig
import com.suhel.llamabro.demo.eventually
import com.suhel.llamabro.demo.runtime.HostState
import com.suhel.llamabro.demo.runtime.ModelHost
import com.suhel.llamabro.demo.runtime.use
import com.suhel.llamabro.hub.HfModel
import com.suhel.llamabro.testing.FakeLlamaBro
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestCoroutineScheduler
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException

/** A borrow of the loaded model (D220): it never loads one, and whatever ends it gives its hold on the model back. */
class ModelBorrowTest {
    private val a = HfModel.parse("unsloth/Qwen3.5-0.8B-GGUF:Q4_K_M")
    private val b = HfModel.parse("unsloth/Qwen3.5-4B-GGUF:Q4_K_M")
    private var onSource: suspend (HfModel) -> ModelSource = { ModelSource.file("/fake/${it.repo}.gguf") }
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val fake = FakeLlamaBro()
    private val host = ModelHost(fake.llamaBro, { onSource(it) }, scope)

    /** Runs a borrower step by step: what is launched on it runs in order, and only when [steps] is told to. */
    private val steps = TestCoroutineScheduler()
    private val stepped = CoroutineScope(SupervisorJob() + StandardTestDispatcher(steps))

    @After fun stop() {
        stepped.cancel()
        scope.cancel()
        runBlocking {
            // a borrow that kept its hold fails here, naming it, rather than hanging the run
            val ended = withTimeoutOrNull(10_000) { host.release().also { scope.coroutineContext[Job]?.join() } }
            assertEquals("a borrow still holds the model", true, ended)
        }
        fake.close()
    }

    private suspend fun isClosed(model: Model): Boolean =
        try {
            model.rawRequest(Endpoint.Control, "{}").toList()
            false
        } catch (_: LlamaBroException.ModelClosed) {
            true
        }

    private suspend fun assertReleases() =
        assertEquals("the borrow gave its hold back", true, withTimeoutOrNull(5_000) { host.release() })

    /** A borrow of [a]'s model that runs until it is cancelled; [borrowed] completes once it has the model. */
    private fun borrowUntilCancelled(borrowed: CompletableDeferred<Model>) =
        scope.async {
            host.borrow(a) {
                borrowed.complete(it)
                awaitCancellation()
            }
        }

    @Test fun aBorrowNeverLoads() =
        runBlocking {
            assertNull("nothing is loaded", host.borrow(a) { "ran" })
            assertEquals(HostState.Idle, host.state.value)
            val model = host.use(b, LoadConfig())
            assertNull("another model is", host.borrow(a) { "ran" })
            assertEquals(HostState.Ready(b, model, LoadConfig()), host.state.value)
            assertSame(model, host.borrow(b) { it })
        }

    @Test fun aBorrowIsRefusedWhileItsModelLoads() =
        runBlocking {
            val gate = CompletableDeferred<Unit>()
            onSource = {
                gate.await()
                ModelSource.file("/fake/a.gguf")
            }
            val pending = async { host.use(a, LoadConfig()) }
            withTimeout(10_000) { host.state.first { it is HostState.Waking } }
            assertNull(withTimeout(10_000) { host.borrow(a) { "ran" } })
            gate.complete(Unit)
            pending.await()
            assertEquals("ran", host.borrow(a) { "ran" })
        }

    /** Each way the model leaves ends the borrow and doesn't wait for it; a lease would hold the model (F195). */
    @Test fun theModelLeavesUnderABorrow() =
        runBlocking {
            val ways: List<Pair<String, suspend () -> Unit>> =
                listOf(
                    "released" to { host.release() },
                    "removed" to { host.removing(a) {} },
                    "replaced by another model" to { host.use(b, LoadConfig()) },
                    "loaded again under another config" to { host.use(a, LoadConfig(slots = 2)) },
                )
            for ((way, leave) in ways) {
                val model = host.use(a, LoadConfig())
                val borrowed = CompletableDeferred<Model>()
                val borrow = borrowUntilCancelled(borrowed)
                assertSame(model, borrowed.await())
                assertTrue(way, withTimeoutOrNull(10_000) { leave().let { true } } == true)
                assertNull(way, withTimeout(10_000) { borrow.await() })
                assertTrue(way, isClosed(model))
            }
        }

    @Test fun aBorrowsModelStaysOpenUntilItHasEnded() =
        runBlocking {
            val model = host.use(a, LoadConfig())
            val borrowed = CompletableDeferred<Model>()
            val cancelled = CompletableDeferred<Unit>()
            val tidied = CompletableDeferred<Unit>()
            val borrow =
                scope.async {
                    host.borrow(a) {
                        borrowed.complete(it)
                        try {
                            awaitCancellation()
                        } finally {
                            cancelled.complete(Unit)
                            withContext(NonCancellable) { tidied.await() }
                        }
                    }
                }
            borrowed.await()
            val release = async { host.release() }
            withTimeout(10_000) { cancelled.await() }
            assertFalse("a request still ending has its model", isClosed(model))
            tidied.complete(Unit)
            assertTrue(withTimeout(10_000) { release.await() })
            assertNull(withTimeout(10_000) { borrow.await() })
            assertTrue(isClosed(model))
        }

    @Test fun aBorrowWhoseCallerIsCancelledLetsTheModelGo() =
        runBlocking {
            host.use(a, LoadConfig())
            val borrowed = CompletableDeferred<Model>()
            val borrow = borrowUntilCancelled(borrowed)
            borrowed.await()
            scope.cancel()
            borrow.join()
            assertTrue("the release waits for the borrow", withTimeoutOrNull(5_000) { host.release() } == true)
        }

    @Test fun aBorrowThatFailsLetsTheModelGo() =
        runBlocking {
            host.use(a, LoadConfig())
            assertThrows(IOException::class.java) { runBlocking { host.borrow(a) { throw IOException("no") } } }
            assertTrue(withTimeoutOrNull(5_000) { host.release() } == true)
        }

    @Test fun aBorrowCancelledBeforeItsBlockStartsLetsTheModelGo() =
        runBlocking {
            host.use(a, LoadConfig())
            var ran = false
            val borrow = stepped.async { host.borrow(a) { ran = true } }
            // queued behind the borrow's own start, which takes the hold, and ahead of its block's
            stepped.async { borrow.cancel() }
            steps.runCurrent()
            assertTrue("the cancel landed", borrow.isCancelled)
            assertFalse("its block never started", ran)
            assertReleases()
        }

    @Test fun aBorrowCancelledBeforeItStartsHoldsNothing() =
        runBlocking {
            host.use(a, LoadConfig())
            val borrow = stepped.async { host.borrow(a) { "ran" } }
            borrow.cancel()
            steps.runCurrent()
            assertReleases()
        }

    @Test fun aModelThatLeavesBeforeItIsWatchedIsNotUsed() =
        runBlocking {
            host.use(a, LoadConfig())
            var ran = false
            val borrow = stepped.async { host.borrow(a) { ran = true } }
            // queued behind the borrow's own start, which takes the hold, and ahead of its watch of the state
            val release = stepped.async { host.release() }
            eventually("both end") {
                steps.runCurrent()
                borrow.isCompleted && release.isCompleted
            }
            assertNull(borrow.await())
            assertFalse("it would have run on a model about to close", ran)
            assertTrue(release.await())
        }

    @Test fun anUnloadCancelsTheSdksOwnRequestAndDoesntWaitForItsAnswer() =
        runBlocking {
            host.use(a, LoadConfig())
            // a title's stream that never ends by itself: only a cancel ends it
            fake.raw(200, "", holdOpen = true)
            val borrow = scope.async { host.borrow(a) { sdkTitle(it, "the prompt") } }
            eventually("the request is under way") { fake.rawRequests.size == 1 }
            assertReleases()
            assertNull(withTimeout(5_000) { borrow.await() })
            eventually("it was cancelled") { fake.cancelledRequests == 1 }
        }
}
