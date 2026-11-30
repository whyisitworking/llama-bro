package com.suhel.llamabro.demo

import com.suhel.llamabro.ModelSource
import com.suhel.llamabro.demo.chat.ModelHost
import com.suhel.llamabro.demo.data.settings.LoadConfig
import com.suhel.llamabro.hub.HfModel
import com.suhel.llamabro.testing.FakeLlamaBro
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.atomic.AtomicBoolean

/**
 * A teardown that waits for a hold a test left fails quickly and says what was held, and runs the rest of the cleanup
 * after the timeout. JUnit reports a failing teardown beside the test's own failure, never instead of it, so the test's
 * error is not hidden.
 */
class TeardownTest {
    private val key = HfModel.parse("unsloth/Qwen3.5-0.8B-GGUF:Q4_K_M")
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val host = ModelHost(FakeLlamaBro().llamaBro, { ModelSource.file("/fake/${it.repo}.gguf") }, scope)

    @Test fun aHoldLeftByATestFailsTheTeardownQuicklySayingWhatIsHeld() {
        runBlocking { host.hold(key, LoadConfig()) } // a lease nobody releases
        val cleaned = AtomicBoolean(false)
        val started = System.nanoTime()

        val failure =
            assertThrows(AssertionError::class.java) {
                tearDown(
                    "host.release()",
                    { "host.state=${host.state.value}" },
                    timeoutMillis = SHORT,
                    wait = { host.release() },
                ) {
                    cleaned.set(true)
                    scope.cancel()
                    throw IllegalStateException("cleanup failed too")
                }
            }
        val seconds = (System.nanoTime() - started) / NANOS_PER_SECOND

        assertTrue(failure.message.orEmpty(), failure.message.orEmpty().contains("host.release() was still waiting"))
        assertTrue(failure.message.orEmpty().contains("host.state=Idle"))
        assertTrue("it failed in $seconds s, not after the full limit", seconds < QUICKLY)
        assertTrue("the rest of the cleanup ran after the timeout", cleaned.get())
        assertEquals("a cleanup failure rides on it", "cleanup failed too", failure.suppressed.single().message)
    }

    @Test fun aWaitThatEndsInTimeThrowsNothingAndStillCleansUp() {
        val cleaned = AtomicBoolean(false)
        tearDown("host.release()", wait = { host.release() }) { cleaned.set(true) }
        assertTrue(cleaned.get())
        scope.cancel()
    }

    @Test fun aWaitThatFailsThrowsItsOwnErrorAfterCleaningUp() {
        val cleaned = AtomicBoolean(false)
        val failure =
            assertThrows(IllegalStateException::class.java) {
                tearDown("host.release()", wait = { error("the wait itself failed") }) { cleaned.set(true) }
            }
        assertEquals("the wait itself failed", failure.message)
        assertTrue(cleaned.get())
    }

    private companion object {
        const val SHORT = 300L
        const val QUICKLY = 5L
        const val NANOS_PER_SECOND = 1_000_000_000L
    }
}
