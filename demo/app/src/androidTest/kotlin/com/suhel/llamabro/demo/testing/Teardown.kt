package com.suhel.llamabro.demo.testing

import kotlinx.coroutines.runBlocking
import java.util.concurrent.atomic.AtomicReference
import kotlin.concurrent.thread

/** How long a test's teardown may wait for what a test left held before the test fails instead. */
private const val TEARDOWN_MILLIS = 10_000L

/**
 * A test's teardown that can never wait for ever. [wait] (a `host.release()` that waits for a lease nobody released, a
 * container's close) runs on a thread of its own and is given about 10 s; past that it is interrupted and abandoned, and
 * the teardown fails saying what it was still waiting for: [held] (what the test can say is still held) and the
 * stack the wait stopped at. A wait that can't be cancelled is no problem for it, since nothing here relies on the
 * wait's cancellation.
 *
 * [cleanup] (the scope, the hub, the rest) always runs after, also when [wait] failed or ran out, so the next test
 * starts clean. A failure of the wait is the one thrown, with a failure of [cleanup] added to it as suppressed. When a
 * test body failed too, JUnit reports that failure and this one together, so the test's own error is never hidden.
 */
fun tearDown(
    what: String,
    held: () -> String = { "" },
    timeoutMillis: Long = TEARDOWN_MILLIS,
    wait: suspend () -> Unit,
    cleanup: () -> Unit = {},
) {
    val failed = AtomicReference<Throwable?>()
    val waiting =
        thread(isDaemon = true, name = "teardown: $what") {
            try {
                runBlocking { wait() }
            } catch (e: Throwable) {
                failed.set(e)
            }
        }
    waiting.join(timeoutMillis)
    var failure: Throwable? = null
    if (waiting.isAlive) {
        val where = waiting.stackTrace.take(STACK_LINES).joinToString("\n    at ")
        waiting.interrupt()
        failure = AssertionError("$what was still waiting after $timeoutMillis ms (${held()}), at:\n    at $where")
    } else {
        failure = failed.get()
    }
    try {
        cleanup()
    } catch (e: Throwable) {
        if (failure == null) failure = e else failure.addSuppressed(e)
    }
    failure?.let { throw it }
}

private const val STACK_LINES = 25
