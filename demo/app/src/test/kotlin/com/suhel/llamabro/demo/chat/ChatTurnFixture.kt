package com.suhel.llamabro.demo.chat

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import com.suhel.llamabro.ModelSource
import com.suhel.llamabro.demo.data.ChatRepository
import com.suhel.llamabro.demo.data.ImageStore
import com.suhel.llamabro.demo.data.MessageState
import com.suhel.llamabro.demo.data.SettingsRepository
import com.suhel.llamabro.demo.data.StoredMessage
import com.suhel.llamabro.demo.eventually
import com.suhel.llamabro.demo.models.FakeScheduler
import com.suhel.llamabro.demo.models.ModelRepository
import com.suhel.llamabro.demo.models.TestHub
import com.suhel.llamabro.demo.models.installedModel
import com.suhel.llamabro.demo.runtime.ModelHost
import com.suhel.llamabro.demo.tearDown
import com.suhel.llamabro.hub.HfModel
import com.suhel.llamabro.testing.FakeLlamaBro
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.rules.TemporaryFolder
import java.io.File

/** Chats over a fake engine and database whose steps a test can hold. */
abstract class ChatTurnFixture {
    @get:Rule val folder = TemporaryFolder()
    protected val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    protected val swift = HfModel.parse("unsloth/Qwen3.5-0.8B-GGUF:Q4_K_M")

    protected val fake = FakeLlamaBro()
    protected val testHub = TestHub()
    protected val hub get() = testHub.hub
    protected val dao = FakeChatDao()
    protected val settings by lazy {
        SettingsRepository(
            PreferenceDataStoreFactory.create(scope = scope) { File(folder.root, "settings.preferences_pb") },
        )
    }
    protected val chats by lazy {
        ChatRepository(
            dao,
            ImageStore(File(folder.root, "images")),
            System::currentTimeMillis,
        )
    }

    /** Where a load finds its files: the hub's installed copy, unless a test holds the load back ([slowLoad]). */
    protected var onSource: suspend (HfModel) -> ModelSource = { hub.installedModel(it) }
    protected val host by lazy { ModelHost(fake.llamaBro, { onSource(it) }, scope) }
    protected val models by lazy { ModelRepository(hub, settings, FakeScheduler(), scope, host) }

    protected var streamer: Streamer? = null
    protected val engine by lazy {
        val custom = streamer
        if (custom != null) {
            ChatEngine(chats, host, models, settings, System::currentTimeMillis, scope, streamer = custom)
        } else {
            ChatEngine(chats, host, models, settings, System::currentTimeMillis, scope)
        }
    }

    @After fun stop() {
        tearDown(host) {
            scope.cancel()
            testHub.close()
        }
    }

    protected fun onPhone(vararg keys: HfModel) {
        testHub.install(*keys)
        models.changed()
    }

    protected fun rows(handle: ChatEngine.ChatHandle): List<StoredMessage> = handle.messages.value

    protected fun reply(text: String) =
        fake.reply {
            content(text)
            timings(promptTokens = 10, predictedTokens = 20)
        }

    protected suspend fun newChat(): ChatEngine.ChatHandle {
        settings.setLastModel(swift.toString())
        onPhone(swift)
        return engine.open(0)
    }

    /** An edit's or a regenerate's cut, held at the database until [release]; [reached] once it waits there. */
    protected class HeldCut {
        private val waiting = CompletableDeferred<Unit>()
        private val gate = CompletableDeferred<Unit>()
        val reached: Boolean get() = waiting.isCompleted

        suspend fun hold() {
            waiting.complete(Unit)
            gate.await()
        }

        fun release() = gate.complete(Unit)
    }

    protected fun holdTheCut(): HeldCut = HeldCut().also { cut -> dao.beforeDeleteFrom = { cut.hold() } }

    /** A load that waits for [gate]: the model stays waking until the test opens it. */
    protected fun slowLoad(gate: CompletableDeferred<Unit>) {
        onSource = {
            gate.await()
            hub.installedModel(it)
        }
    }

    /** A chat with one answered message, and its id. */
    protected suspend fun answeredChat(): ChatEngine.ChatHandle {
        reply("First.")
        val chat = newChat()
        assertTrue(chat.send("first", emptyList()))
        eventually("answered") { rows(chat).count { it.state == MessageState.Done } == 2 }
        eventually("no turn under way") { !engine.replying.value }
        return chat
    }
}
