package com.suhel.llamabro.demo

import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class TeardownTest {
    @Test fun aWaitPastItsLimitFailsEvenWhenItCannotBeCancelledAndStillCleansUp() {
        var cleaned = false
        val failure =
            assertThrows(AssertionError::class.java) {
                // the wait ends by itself, so without the limit this fails rather than hangs
                tearDown("the model", timeoutMillis = 100, wait = { withContext(NonCancellable) { delay(30_000) } }) {
                    cleaned = true
                }
            }

        assertTrue(failure.message, failure.message.orEmpty().startsWith("the model was still waiting after 100 ms"))
        assertTrue(
            "it says where",
            failure.cause
                ?.stackTrace
                .orEmpty()
                .any { it.methodName == "joinBlocking" },
        )
        assertTrue("it cleaned up", cleaned)
    }

    @Test fun aWaitThatEndsInTimeCleansUpAfterwards() {
        var waited = false
        var cleaned = false
        tearDown("the model", wait = { waited = true }) { cleaned = waited }
        assertTrue("it cleaned up once the wait had ended", cleaned)
    }

    @Test fun aWaitsFailureIsThrownWithTheCleanupsFailureSuppressed() {
        val failure =
            assertThrows(IllegalStateException::class.java) {
                tearDown("the model", wait = { error("the wait failed") }) { error("the cleanup failed") }
            }

        assertEquals("the wait failed", failure.message)
        assertEquals("the cleanup failed", failure.suppressed.single().message)
    }
}
