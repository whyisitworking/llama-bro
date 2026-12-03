package com.suhel.llamabro.demo.server

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import com.suhel.llamabro.server.KeyMatching
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class ServerKeyTest {
    @get:Rule val folder = TemporaryFolder()
    private val scopes = mutableListOf<CoroutineScope>()

    /** A new store on the same file, as after a process restart. */
    private fun settings(): ServerSettings {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO).also(scopes::add)
        return ServerSettings(
            PreferenceDataStoreFactory.create(scope = scope) { File(folder.root, "settings.preferences_pb") },
        )
    }

    private fun keys() = ServerKey(settings())

    /** Lets go of the file, as a process that ends does: DataStore refuses a second store on a file still held. */
    private suspend fun restart() = scopes.forEach { checkNotNull(it.coroutineContext[Job]).cancelAndJoin() }

    @After fun stop() = scopes.forEach { it.cancel() }

    /** No key is made: serving waits for the person's own (D249). */
    @Test fun thereIsNoKeyUntilThePersonTypesOne() =
        runBlocking {
            val keys = keys()
            assertNull(keys.value.first())
            assertTrue(runCatching { keys.current() }.isFailure)
        }

    @Test fun thePersonsKeyIsKeptAsTypedAcrossRestarts() =
        runBlocking {
            keys().set("  my own Key-1  ")
            restart()
            val keys = keys()
            assertEquals("my own Key-1", keys.current())
            assertEquals("my own Key-1", keys.value.first())
            assertTrue(runCatching { keys.set(" ") }.isFailure)
        }

    /** A key an earlier version made stays, matched as it was, so the computers using it keep working. */
    @Test fun aMadeKeyIsKeptAndMatchedAsBefore() =
        runBlocking {
            settings().setKey("K7QM4RTX9HCD2WNB")
            restart()
            val key = keys().current()
            assertEquals("K7QM4RTX9HCD2WNB", key)
            assertEquals(KeyMatching.Typable, ServerKey.matchingFor(key))
            assertEquals("K7QM-4RTX-9HCD-2WNB", ServerKey.shown(key))
        }

    @Test fun thePersonsKeyIsMatchedExactlyAndShownAsTyped() {
        assertEquals(KeyMatching.Exact, ServerKey.matchingFor("my own Key-1"))
        assertEquals("my own Key-1", ServerKey.shown("my own Key-1"))
    }
}
