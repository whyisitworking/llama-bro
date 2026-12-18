package com.suhel.llamabro.demo.testing

import androidx.test.platform.app.InstrumentationRegistry
import com.suhel.llamabro.devicetest.ForeignCode
import com.suhel.llamabro.devicetest.StaleThreadLocals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import java.io.File
import java.lang.ref.WeakReference

/** The StrictMode gate must catch what it claims to: a test that never fails proves nothing. */
class StrictModeGateTest {
    @get:Rule val app = TestAppRule()

    @Test fun mainThreadDiskIoOfOursIsCaught() {
        val dir = InstrumentationRegistry.getInstrumentation().targetContext.filesDir
        val before = StrictViolations.count()
        InstrumentationRegistry.getInstrumentation().runOnMainSync { File(dir, "strict-probe").writeText("x") }
        // StrictMode delivers violations a moment after the call: wait until the count stops moving
        var last = -1
        while (StrictViolations.count() != last) {
            last = StrictViolations.count()
            Thread.sleep(300)
        }
        assertTrue("a main-thread write by test code of ours is recorded", StrictViolations.count() > before)
        StrictViolations.reset() // this test caused them on purpose
    }

    @Test fun aStaleThreadLocalIsDroppedBeforeTheNextTest() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        lateinit var value: WeakReference<Any>
        // a thread-local set on the main thread and then forgotten, as a cancelled coroutine leaves one (F242)
        instrumentation.runOnMainSync { value = WeakReference(Any().also { ThreadLocal<Any>().set(it) }) }
        collectGarbage { false }
        assertNotNull("the main thread's map still holds the value of a thread-local that is gone", value.get())
        instrumentation.runOnMainSync { StaleThreadLocals.drop() }
        collectGarbage { value.get() == null }
        assertNull("once dropped, nothing holds it", value.get())
    }

    /** Collects up to [ROUNDS] times, until [done]. */
    private fun collectGarbage(done: () -> Boolean) {
        repeat(ROUNDS) {
            Runtime.getRuntime().gc()
            System.runFinalization()
            if (done()) return
        }
    }

    @Test fun onlyTheKnownForeignSourcesAreExempt() {
        assertTrue(
            ForeignCode.isForeign(listOf("java.io.File", "com.oplus.uifirst.Utils", "android.view.ViewRootImpl")),
        )
        assertTrue(
            ForeignCode.isForeign(
                listOf(
                    "java.util.zip.ZipFile",
                    "com.google.android.apps.common.testing.accessibility.framework.strings.X",
                ),
            ),
        )
        assertTrue(ForeignCode.isForeign(listOf("libcore.io.Os", "com.android.server.am.Foo")))
        assertTrue(
            "StrictMode's own collection before it counts activities",
            ForeignCode.isForeign(
                listOf("java.lang.System.gc", "android.os.StrictMode.decrementExpectedActivityCount"),
            ),
        )
        assertFalse(
            "any other StrictMode frame is no excuse",
            ForeignCode.isForeign(listOf("android.os.StrictMode.onReadFromDisk", "java.io.File.exists")),
        )
        assertFalse(
            "unknown sources fail",
            ForeignCode.isForeign(listOf("java.io.File", "androidx.room.RoomDatabase")),
        )
        assertTrue(
            "the phone maker's code doing the I/O inside a call of ours is its own (D242)",
            ForeignCode.isForeign(listOf("com.oplus.uifirst.Utils", "com.suhel.llamabro.demo.MainActivity")),
        )
        assertTrue(
            "the phone maker's classes in Android's own packages, and the loader that plugs them in",
            ForeignCode.isForeign(
                listOf(
                    "java.io.File.exists",
                    "android.widget.OplusScrollOptimizationHelper.parseConfigFile",
                    "system.ext.loader.core.ExtLoader.create",
                    "android.widget.ScrollView.<init>",
                    "com.suhel.llamabro.download.MainActivity.layout",
                ),
            ),
        )
        assertFalse(
            "Android's own API called by our code on the main thread is ours",
            ForeignCode.isForeign(
                listOf(
                    "java.io.File.exists",
                    "android.app.ContextImpl.getSharedPreferences",
                    "com.suhel.llamabro.demo.MainActivity.onCreate",
                ),
            ),
        )
        assertFalse(
            "a foreign frame below ours is no excuse: our code did the I/O",
            ForeignCode.isForeign(
                listOf("java.io.File.exists", "com.suhel.llamabro.demo.X", "com.oplus.uifirst.Utils"),
            ),
        )
        assertTrue(
            "a closeable Android's insets code leaked, with no frame of ours, is the system's (F243, D287)",
            ForeignCode.isForeign(
                listOf(
                    "android.os.StrictMode\$AndroidCloseGuardReporter.report",
                    "android.view.SurfaceControl.finalize",
                ),
                callsite = "InsetsSourceControl",
            ),
        )
        assertFalse(
            "the same callsite under a frame of ours is ours",
            ForeignCode.isForeign(
                listOf("android.view.SurfaceControl.finalize", "com.suhel.llamabro.demo.X"),
                callsite = "InsetsSourceControl",
            ),
        )
        assertFalse(
            "any other leaked closeable with no frame of ours is still ours",
            ForeignCode.isForeign(listOf("java.lang.Daemons\$FinalizerDaemon.run"), callsite = "FileInputStream"),
        )
        assertEquals(0, StrictViolations.count())
    }

    private companion object {
        const val ROUNDS = 5
    }
}
