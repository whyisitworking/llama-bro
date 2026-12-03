package com.suhel.llamabro.hub

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.suhel.llamabro.devicetest.StrictGuardRule
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/** `LlamaBroHub.create` keeps its promise of being cheap on the main thread, under every StrictMode guard. */
@RunWith(AndroidJUnit4::class)
class HubCreateDeviceTest {
    @get:Rule(order = Int.MIN_VALUE)
    val strict = StrictGuardRule()

    private val instrumentation get() = InstrumentationRegistry.getInstrumentation()

    @Test fun createTouchesNoDiskOnTheMainThread() {
        val folder = File(instrumentation.targetContext.noBackupFilesDir, "llamabro/hub-create")
        val config = HubConfig { cacheDir = folder }
        // the rule fails the test on any violation the main thread raised
        instrumentation.runOnMainSync { LlamaBroHub.create(instrumentation.targetContext, config) }
    }

    @Test fun theDefaultFolderIsTheOneNoBackupFilesDirNames() {
        val context = instrumentation.targetContext
        assertEquals(context.noBackupFilesDir, LlamaBroHub.noBackupDirOf(context))
    }
}
