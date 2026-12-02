package com.suhel.llamabro.demo

import com.suhel.llamabro.demo.runtime.ModelHost
import kotlinx.coroutines.runBlocking
import java.util.concurrent.ExecutionException
import java.util.concurrent.FutureTask
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException
import kotlin.concurrent.thread

private const val TEARDOWN_MILLIS = 10_000L

/**
 * Runs [wait], then [cleanup], which runs however [wait] ends. A [wait] still going after [timeoutMillis] fails the
 * test: something the test held was never let go, and would otherwise hang the whole run. [wait] has a thread of its
 * own, so the limit holds even when it blocks or can't be cancelled.
 */
fun tearDown(what: String, timeoutMillis: Long = TEARDOWN_MILLIS, wait: suspend () -> Unit, cleanup: () -> Unit = {}) {
    // use, not finally: a failing cleanup is added to the wait's failure instead of replacing it
    AutoCloseable(cleanup).use {
        val waiting = FutureTask { runBlocking { wait() } }
        val waiter = thread(isDaemon = true, name = "teardown: $what") { waiting.run() }
        try {
            waiting.get(timeoutMillis, TimeUnit.MILLISECONDS)
        } catch (_: TimeoutException) {
            // not interrupted: that would skip the rest of a close that is only late, and leave its database open
            val where = Throwable("where it waited").apply { stackTrace = waiter.stackTrace }
            throw AssertionError("$what was still waiting after $timeoutMillis ms: the test left something held", where)
        } catch (e: ExecutionException) {
            throw e.cause ?: e
        }
    }
}

/** Closes [host]'s model, which waits for every lease on it, then runs [cleanup]. */
fun tearDown(host: ModelHost, cleanup: () -> Unit) {
    tearDown("host.release()", wait = { host.release() }, cleanup = cleanup)
}
