package com.suhel.llamabro.demo.server

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.suhel.llamabro.demo.data.SettingsRepository
import com.suhel.llamabro.demo.runtime.ModelHost
import com.suhel.llamabro.hub.HfModel
import com.suhel.llamabro.testing.FakeLlamaBro
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowLog
import java.io.File
import java.io.IOException

/** What server mode writes to Android's log when it can't serve. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35])
class ServerModeLogTest {
    @get:Rule val folder = TemporaryFolder()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    @After fun stop() = scope.cancel()

    @Test fun onlyTheExceptionsClassIsLogged() =
        runBlocking {
            val store = PreferenceDataStoreFactory.create(scope = scope) { File(folder.root, "s.preferences_pb") }
            val host = ModelHost(FakeLlamaBro().llamaBro, { throw IOException("secret path") }, scope)
            val server = ServerMode(host, SettingsRepository(store), ServerKey(ServerSettings(store)), scope)
            server.start(HfModel.parse("unsloth/Qwen3.5-0.8B-GGUF:Q4_K_M"), 1)

            assertEquals(ServingState.Failed(ServingFailure.LoadFailed), server.state.value)
            val line = ShadowLog.getLogsForTag("ServerMode").single()
            assertTrue(line.msg, "IOException" in line.msg)
            assertTrue(line.msg, "secret path" !in line.msg)
            assertNull(line.throwable)
            val leaks = ShadowLog.getLogs().filter { "secret path" in "${it.msg} ${it.throwable}" }
            assertTrue("$leaks", leaks.isEmpty())
        }
}
