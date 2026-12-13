package com.suhel.llamabro.devicetest

import android.os.StrictMode
import android.os.strictmode.Violation
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertTrue
import org.junit.rules.TestRule
import org.junit.runner.Description
import org.junit.runners.model.Statement
import java.util.concurrent.CopyOnWriteArrayList

/**
 * Every StrictMode guard Android has, on the main thread and for the whole process, while the test runs (D240): a
 * violation fails the test, whoever raised it, a library included, unless it comes only from code outside the app's
 * APK (the system server, the phone maker's UI code, the accessibility test framework, StrictMode's own activity
 * count, which collects garbage before it counts; a leak it then finds still fails). The SDK's and the design
 * system's device tests use it, outermost: `@get:Rule(order = Int.MIN_VALUE) val strict = StrictGuardRule()`.
 */
class StrictGuardRule : TestRule {
    private val seen = CopyOnWriteArrayList<String>()

    override fun apply(base: Statement, description: Description): Statement =
        object : Statement() {
            override fun evaluate() {
                val instrumentation = InstrumentationRegistry.getInstrumentation()
                var thread: StrictMode.ThreadPolicy? = null
                val vm = StrictMode.getVmPolicy()
                instrumentation.runOnMainSync {
                    // an earlier test's activity held only by a stale thread-local is not this test's (F242)
                    StaleThreadLocals.drop()
                    thread = StrictMode.getThreadPolicy()
                    StrictMode.setThreadPolicy(
                        StrictMode.ThreadPolicy
                            .Builder()
                            .detectAll()
                            .penaltyLog()
                            .penaltyListener(Runnable::run) { record(it) }
                            .build(),
                    )
                }
                StrictMode.setVmPolicy(
                    StrictMode.VmPolicy
                        .Builder()
                        .detectAll()
                        .penaltyLog()
                        .penaltyListener(Runnable::run) { record(it) }
                        .build(),
                )
                try {
                    base.evaluate()
                    // a leaked closeable or cursor is reported by its finalizer: collect now, on this thread (not the
                    // main one), so this test's leaks are charged to it and not to the next
                    System.gc()
                    System.runFinalization()
                } finally {
                    instrumentation.runOnMainSync { StrictMode.setThreadPolicy(thread) }
                    StrictMode.setVmPolicy(vm)
                }
                assertTrue("StrictMode violations:\n" + seen.joinToString("\n--\n"), seen.isEmpty())
            }
        }

    private fun record(violation: Violation) {
        if (ForeignCode.isForeign(violation)) return
        seen += violation.stackTraceToString().lineSequence().take(STACK_LINES).joinToString("\n")
    }

    private companion object {
        const val STACK_LINES = 70
    }
}
