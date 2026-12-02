package com.suhel.llamabro.demo.chat

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import com.suhel.llamabro.ModelInfo
import com.suhel.llamabro.ModelSource
import com.suhel.llamabro.ModelTask
import com.suhel.llamabro.demo.data.AudioStore
import com.suhel.llamabro.demo.data.ChatRepository
import com.suhel.llamabro.demo.data.DocumentStore
import com.suhel.llamabro.demo.data.ImageStore
import com.suhel.llamabro.demo.data.MessageKind
import com.suhel.llamabro.demo.data.MessageState
import com.suhel.llamabro.demo.data.SettingsRepository
import com.suhel.llamabro.demo.data.StoredMessage
import com.suhel.llamabro.demo.data.db.MessageDocument
import com.suhel.llamabro.demo.data.loadConfig
import com.suhel.llamabro.demo.eventually
import com.suhel.llamabro.demo.models.FakeScheduler
import com.suhel.llamabro.demo.models.ModelRepository
import com.suhel.llamabro.demo.models.TestHub
import com.suhel.llamabro.demo.models.installedModel
import com.suhel.llamabro.demo.runtime.Limit
import com.suhel.llamabro.demo.runtime.ModelHost
import com.suhel.llamabro.demo.tearDown
import com.suhel.llamabro.hub.HfModel
import com.suhel.llamabro.rag.Chunker
import com.suhel.llamabro.rag.Document
import com.suhel.llamabro.rag.EmbeddingFormat
import com.suhel.llamabro.rag.Library
import com.suhel.llamabro.testing.FakeLlamaBro
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.onCompletion
import kotlinx.coroutines.flow.toList
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okio.Path.Companion.toPath
import okio.fakefilesystem.FakeFileSystem
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.rules.TemporaryFolder
import java.io.File

/** Chats with attached documents over a fake engine, with indexes and a library a test can break. */
abstract class ChatDocumentsFixture {
    @get:Rule val folder = TemporaryFolder()
    protected val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    protected val swift = HfModel.parse("unsloth/Qwen3.5-0.8B-GGUF:Q4_K_M")
    protected val fake = FakeLlamaBro()
    protected val testHub = TestHub()
    protected val dao = FakeChatDao()
    protected val settings by lazy {
        SettingsRepository(
            PreferenceDataStoreFactory.create(scope = scope) { File(folder.root, "settings.preferences_pb") },
        )
    }
    protected val store by lazy { DocumentStore(File(folder.root, "documents")) }
    protected val chats by lazy {
        ChatRepository(
            dao,
            ImageStore(File(folder.root, "images")),
            System::currentTimeMillis,
            AudioStore(File(folder.root, "audio")),
            store,
        )
    }

    /** Runs as a load starts, which waits for it. */
    @Volatile protected var beforeLoad: suspend () -> Unit = {}
    protected val host by lazy {
        ModelHost(
            fake.llamaBro,
            {
                beforeLoad()
                testHub.hub.installedModel(it)
            },
            scope,
        )
    }
    protected val models by lazy { ModelRepository(testHub.hub, settings, FakeScheduler(), scope, host) }

    protected fun unit(i: Int): FloatArray = FloatArray(4) { if (it == i) 1f else 0f }

    protected suspend fun libraryOf(id: String, title: String, text: String): Library {
        val embedder = fake.llamaBro.loadModel(ModelSource.file("/e.gguf")) { task = ModelTask.Embedding() }
        fake.embeddings(unit(3)) // the library's probe
        val library =
            Library.open(FakeFileSystem(), "/$id".toPath(), embedder, EmbeddingFormat.None, Chunker(maxTokens = 64))
        fake.embeddings(unit(0))
        library.add(Document(id, title, text)).toList()
        return library
    }

    /** The long documents' indexes, over the fake engine's embedder. */
    protected inner class Indexes : DocumentIndexes {
        var embedderHere = true
        var broken = false
        val indexed = mutableMapOf<String, Library>()

        /** Whether each search was marked while it ran. */
        val marked = mutableListOf<Boolean>()

        override suspend fun hasEmbedder() = embedderHere

        override suspend fun <T> use(
            document: MessageDocument,
            text: suspend () -> String,
            block: suspend (Library) -> T,
        ): T {
            marked += mark(document.file).exists()
            check(!broken) { "the index broke" }
            val library = indexed[document.file] ?: libraryOf(document.file, document.name, text().take(SAMPLE))
            indexed[document.file] = library
            fake.embeddings(unit(0)) // the query
            return block(library)
        }
    }

    protected val indexes = Indexes()

    /** What says that a search of [name] began and hasn't ended. */
    protected fun mark(name: String) = File(folder.root, "documents/searching/$name")

    /** Whether the model calls tools. */
    protected var usesTools = true

    /** Runs once, as the next reply ends and before the next question is looked at. */
    protected var afterReply: () -> Unit = {}

    protected val engine by lazy {
        ChatEngine(
            chats,
            host,
            models,
            settings,
            System::currentTimeMillis,
            scope,
            chatLibrary =
                object : ChatLibrary {
                    override val hasDocuments = MutableStateFlow(true)
                    private var open: Library? = null

                    override suspend fun <T> use(block: suspend (Library) -> T): T {
                        val library = open ?: libraryOf("mine", "Mine", "Pets need a deposit.").also { open = it }
                        fake.embeddings(unit(0)) // the query
                        return block(library)
                    }

                    override suspend fun documentText(documentId: String): String? = null
                },
            documents = ChatDocuments(store, indexes),
            // raw answers are used before replies, so a later question's counts are queued once the reply is in
            streamer = { convo, text, media, options ->
                sdkStream(convo, text, media, options).onCompletion {
                    afterReply()
                    afterReply = {}
                }
            },
            callsTools = { _: ModelInfo -> usesTools },
        )
    }

    @After fun stop() {
        tearDown(host) {
            scope.cancel()
            testHub.close()
        }
    }

    protected suspend fun install() {
        testHub.install(swift)
        models.changed()
    }

    protected suspend fun newChat(installed: Boolean = true): ChatEngine.ChatHandle {
        settings.setLastModel(swift.toString())
        if (installed) install()
        return engine.open(0)
    }

    /** A chat whose model is loaded: a draft's document is decided before it is taken. */
    protected suspend fun loadedChat(): ChatEngine.ChatHandle =
        newChat().also { host.hold(swift, settings.settings.first().loadConfig).release() }

    protected suspend fun draft(text: String = "Pets are allowed.", name: String = "Lease.pdf", pages: Int? = 2) =
        MessageDocument(store.save(text), name, pages)

    /** The engine's answers to one decision: how long the document is, and, when that fits, the whole prompt. */
    protected fun counts(document: Int, prompt: Int? = null) {
        fake.raw(200, """{"tokens":${List(document) { 1 }}}""")
        if (prompt != null) fake.raw(200, """{"input_tokens":$prompt}""")
    }

    protected suspend fun rows(chat: ChatEngine.ChatHandle): List<StoredMessage> =
        chats.messages(chat.chatId.value).first()

    protected suspend fun answered(chat: ChatEngine.ChatHandle, count: Int) =
        eventually("$count answered") {
            chat.chatId.value != 0L &&
                rows(chat).count { it.kind == MessageKind.Assistant && it.state == MessageState.Done } == count
        }

    protected fun asked(n: Int): List<String> =
        Json
            .parseToJsonElement(fake.chatRequests[n])
            .jsonObject
            .getValue("messages")
            .jsonArray
            .map {
                it.jsonObject
                    .getValue("content")
                    .jsonPrimitive.content
            }

    protected suspend fun assertNotTaken(chat: ChatEngine.ChatHandle, limit: Limit) {
        val document = draft()
        counts(document = 5_000)
        assertFalse(chat.send("Can I have a cat?", document = document))
        assertEquals(limit, chat.limit.value)
        assertTrue("the draft keeps it", store.draftFile(document.file).exists())
        assertEquals("nothing is stored", 0L, chat.chatId.value)
        eventually("the model is let go") { !engine.replying.value }
    }

    /** The messages of the last prompt that was counted, as roles and words. */
    protected fun counted(): List<Pair<String, String>> =
        Json
            .parseToJsonElement(fake.rawRequests.last { "messages" in it.body }.body)
            .jsonObject
            .getValue("messages")
            .jsonArray
            .map { it.jsonObject }
            .map { it.getValue("role").jsonPrimitive.content to it.getValue("content").jsonPrimitive.content }

    protected companion object {
        /** Enough for one passage, which is all the fake embedder has a vector for. */
        const val SAMPLE = 40
    }
}
