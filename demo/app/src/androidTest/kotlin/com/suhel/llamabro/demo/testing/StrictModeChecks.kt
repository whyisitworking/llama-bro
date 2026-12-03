package com.suhel.llamabro.demo.testing

import android.os.StrictMode
import android.os.strictmode.Violation
import androidx.test.platform.app.InstrumentationRegistry
import com.suhel.llamabro.devicetest.ForeignCode
import org.junit.Assert.assertTrue
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.Executor

/**
 * Runs [block] on the main thread under a StrictMode policy that collects disk and network violations, and fails
 * with their descriptions if there were any. For a single call you suspect; [TestDemoApp] already kills the process
 * on any violation during every test.
 */
fun <T> assertNoMainThreadIo(block: () -> T): T {
    val violations = mutableListOf<String>()
    var result: Result<T>? = null
    InstrumentationRegistry.getInstrumentation().runOnMainSync {
        val previous = StrictMode.getThreadPolicy()
        StrictMode.setThreadPolicy(
            StrictMode.ThreadPolicy
                .Builder()
                .detectDiskReads()
                .detectDiskWrites()
                .detectNetwork()
                .penaltyListener(Executor { it.run() }) { violations += it.stackTraceToString().lineSequence().first() }
                .build(),
        )
        try {
            result = runCatching(block)
        } finally {
            StrictMode.setThreadPolicy(previous)
        }
    }
    assertTrue("main-thread I/O: $violations", violations.isEmpty())
    return result!!.getOrThrow()
}

/**
 * The StrictMode violations of the current test, from every guard (D240), whoever raised them: a library's count as the
 * app's to fix. Only one raised inside code that isn't in the APK is left out, as the SDK's device tests leave it out
 * ([ForeignCode], D242).
 */
object StrictViolations {
    private val own = CopyOnWriteArrayList<String>()

    fun record(violation: Violation) {
        if (!ForeignCode.isForeign(violation)) {
            own +=
                violation
                    .stackTraceToString()
                    .lineSequence()
                    .take(70)
                    .joinToString("\n")
        }
    }

    fun count() = own.size

    fun reset() = own.clear()

    fun assertNone() = assertTrue("StrictMode violations:\n" + own.joinToString("\n--\n"), own.isEmpty())
}
