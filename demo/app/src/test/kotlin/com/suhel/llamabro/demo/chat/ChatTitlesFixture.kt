package com.suhel.llamabro.demo.chat

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import com.suhel.llamabro.Model
import com.suhel.llamabro.ModelSource
import com.suhel.llamabro.demo.data.AudioStore
import com.suhel.llamabro.demo.data.ChatRepository
import com.suhel.llamabro.demo.data.ImageStore
import com.suhel.llamabro.demo.data.MessageKind
import com.suhel.llamabro.demo.data.MessageState
import com.suhel.llamabro.demo.data.SettingsRepository
import com.suhel.llamabro.demo.eventually
import com.suhel.llamabro.demo.models.FakeScheduler
import com.suhel.llamabro.demo.models.ModelRepository
import com.suhel.llamabro.demo.models.TestHub
import com.suhel.llamabro.demo.models.installedModel
import com.suhel.llamabro.demo.runtime.ModelHost
import com.suhel.llamabro.hub.HfModel
import com.suhel.llamabro.testing.FakeLlamaBro
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Rule
import org.junit.rules.TemporaryFolder
import java.io.File
import java.util.Collections

/** An engine over the fake SDK whose titles ([asked]) a test answers when it chooses (D220). */
abstract class ChatTitlesFixture {
    @get:Rule val folder = TemporaryFolder()
    protected val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    protected val swift = HfModel.parse("unsloth/Qwen3.5-0.8B-GGUF:Q4_K_M")
    protected val deep = HfModel.parse("unsloth/Qwen3.5-4B-GGUF:Q4_K_M")
    protected val fake = FakeLlamaBro()
    protected val testHub = TestHub()
    protected val dao = FakeChatDao()
    protected val served = MutableStateFlow<HfModel?>(null)
    protected val settings by lazy {
        SettingsRepository(
            PreferenceDataStoreFactory.create(scope = scope) { File(folder.root, "settings.preferences_pb") },
        )
    }
    protected val images by lazy { ImageStore(File(folder.root, "images")) }
    protected val audio by lazy { AudioStore(File(folder.root, "audio")) }
    protected val chats by lazy { ChatRepository(dao, images, System::currentTimeMillis, audio) }

    /** Where a load finds its files: the hub's installed copy, unless a test holds the load back. */
    protected var onSource: suspend (HfModel) -> ModelSource = { testHub.hub.installedModel(it) }
    protected val host by lazy { ModelHost(fake.llamaBro, { onSource(it) }, scope) }
    protected val models by lazy { ModelRepository(testHub.hub, settings, FakeScheduler(), scope, host) }
    protected var streamer: Streamer = ::sdkStream

    /** Whether the loaded model is big enough to be asked; the fake's models have no size of their own. */
    protected var writesTitles = true
    protected val engine by lazy {
        ChatEngine(
            chats,
            host,
            models,
            settings,
            System::currentTimeMillis,
            scope,
            streamer = streamer,
            served = served,
            askTitle = ::ask,
            writesTitles = { writesTitles },
        )
    }

    /** A title asked for: its [prompt], the [model] it was asked of, the [answer] the test gives, and its end. */
    protected class Asked(val model: Model, val prompt: String) {
        val answer = CompletableDeferred<String?>()
        val ended = CompletableDeferred<Unit>()

        /** It was cancelled rather than answered. */
        val cancelled get() = ended.isCompleted && !answer.isCompleted
    }

    /** Every title asked for, in order. */
    protected val asked: MutableList<Asked> = Collections.synchronizedList(mutableListOf())

    private suspend fun ask(model: Model, prompt: String): String? {
        val request = Asked(model, prompt).also { asked += it }
        try {
            return request.answer.await()
        } finally {
            request.ended.complete(Unit)
        }
    }

    protected suspend fun askedFor(count: Int): Asked {
        eventually("title $count is asked for") { asked.size >= count }
        return asked[count - 1]
    }

    private val gates: MutableList<CompletableDeferred<Unit>> = Collections.synchronizedList(mutableListOf())

    /**
     * Something a test waits at or holds work back with. Every one is opened as the test ends: storing a row can't be
     * cancelled, so one left shut by a failed assertion would keep the scope from ending, and hide the failure.
     */
    protected fun gate() = CompletableDeferred<Unit>().also { gates += it }

    @After fun stop() {
        gates.toList().forEach { it.complete(Unit) }
        // the engine's work first, so nothing it holds keeps the release waiting
        scope.cancel()
        runBlocking {
            val joined = withTimeoutOrNull(TEARDOWN_MILLIS) { scope.coroutineContext[Job]?.join() }
            assertNotNull("the engine's work didn't end after its scope's cancel", joined)
            assertEquals("the model is still held", true, withTimeoutOrNull(TEARDOWN_MILLIS) { host.release() })
        }
        testHub.close()
        fake.close()
    }

    protected suspend fun install() {
        testHub.install(swift, deep)
        models.changed()
        settings.setLastModel(swift.toString())
    }

    protected suspend fun newChat(): ChatEngine.ChatHandle {
        install()
        return engine.open(0)
    }

    /** A new chat whose first message, [text], was answered with [reply]. */
    protected suspend fun answeredChat(text: String = "Plan my week", reply: String = "Sure."): ChatEngine.ChatHandle {
        fake.reply { content(reply) }
        val chat = newChat()
        chat.send(text)
        answered(chat, 1)
        return chat
    }

    protected suspend fun answered(chat: ChatEngine.ChatHandle, count: Int) =
        eventually("$count answered") {
            chat.messages.value.count { it.kind == MessageKind.Assistant && it.state == MessageState.Done } == count &&
                !chat.busy.value
        }

    protected suspend fun title(chatId: Long): String? = dao.chat(chatId)?.title

    protected suspend fun titles(): List<String> = chats.chats().first().map { it.title }

    private companion object {
        const val TEARDOWN_MILLIS = 10_000L
    }
}
