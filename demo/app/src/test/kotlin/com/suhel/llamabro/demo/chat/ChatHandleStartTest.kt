package com.suhel.llamabro.demo.chat

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import com.suhel.llamabro.demo.data.ChatRepository
import com.suhel.llamabro.demo.data.ImageStore
import com.suhel.llamabro.demo.data.SettingsRepository
import com.suhel.llamabro.demo.models.FakeScheduler
import com.suhel.llamabro.demo.models.ModelRepository
import com.suhel.llamabro.demo.models.TestHub
import com.suhel.llamabro.demo.models.installedModel
import com.suhel.llamabro.demo.tearDown
import com.suhel.llamabro.hub.HfModel
import com.suhel.llamabro.testing.FakeLlamaBro
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.util.Collections
import kotlin.coroutines.CoroutineContext

/**
 * A chat's handle starts its background work only once every field it reads is set: on a dispatcher that runs a
 * coroutine the moment it is launched, work started from the middle of the constructor read a field declared further
 * down as null (the pump's `rewrites`), which on the real, multi-threaded dispatcher happened now and then.
 */
class ChatHandleStartTest {
    @get:Rule val folder = TemporaryFolder()
    private val failures: MutableList<Throwable> = Collections.synchronizedList(mutableListOf())

    // the settings, the hub and the host on an ordinary pool; the engine, whose handles are under test, on a dispatcher
    // that runs each coroutine the moment it is launched, so one started mid-constructor runs before the fields below it
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val eager =
        CoroutineScope(SupervisorJob() + Immediate + CoroutineExceptionHandler { _, e -> failures += e })
    private val swift = HfModel.parse("unsloth/Qwen3.5-0.8B-GGUF:Q4_K_M")
    private val fake = FakeLlamaBro()
    private val testHub = TestHub()
    private val settings by lazy {
        SettingsRepository(
            PreferenceDataStoreFactory.create(scope = scope) { File(folder.root, "settings.preferences_pb") },
        )
    }
    private val chats by lazy {
        ChatRepository(FakeChatDao(), ImageStore(File(folder.root, "images")), System::currentTimeMillis)
    }
    private val host by lazy { ModelHost(fake.llamaBro, { testHub.hub.installedModel(it) }, scope) }
    private val models by lazy { ModelRepository(testHub.hub, settings, FakeScheduler(), scope, host) }
    private val engine by lazy { ChatEngine(chats, host, models, settings, System::currentTimeMillis, eager) }

    @After fun stop() {
        tearDown("host.release()", { "host.state=${host.state.value}" }, wait = { host.release() }) {
            eager.cancel()
            scope.cancel()
            testHub.close()
        }
    }

    @Test fun aChatOpenedWithAModelOnThePhoneStartsWithoutReadingAFieldBeforeItIsSet() =
        runBlocking {
            testHub.install(swift)
            settings.setLastModel(swift.toString())
            models.changed()
            engine.open(0).close()
            assertEquals("work started by the handle failed", emptyList<Throwable>(), failures.toList())
        }
}

/** Runs each task on the caller's thread the moment it is dispatched, as a busy pool may: no later, no queue. */
private object Immediate : CoroutineDispatcher() {
    override fun dispatch(context: CoroutineContext, block: Runnable) = block.run()
}
