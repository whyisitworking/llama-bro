package com.suhel.llamabro.demo.chat

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import com.suhel.llamabro.ModelInfo
import com.suhel.llamabro.ModelSource
import com.suhel.llamabro.ModelTask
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
import com.suhel.llamabro.demo.letAWrongActionLand
import com.suhel.llamabro.demo.models.Catalog
import com.suhel.llamabro.demo.models.FakeScheduler
import com.suhel.llamabro.demo.models.ModelRepository
import com.suhel.llamabro.demo.models.TestHub
import com.suhel.llamabro.demo.models.installedModel
import com.suhel.llamabro.demo.tearDown
import com.suhel.llamabro.hub.HfModel
import com.suhel.llamabro.rag.Chunker
import com.suhel.llamabro.rag.Document
import com.suhel.llamabro.rag.EmbeddingFormat
import com.suhel.llamabro.rag.Library
import com.suhel.llamabro.testing.FakeLlamaBro
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancel
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.onCompletion
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okio.Path.Companion.toPath
import okio.fakefilesystem.FakeFileSystem
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/** A chat with attached documents: whole or searched, decided once, and never answered without them. */
class ChatDocumentsTest {
    @get:Rule val folder = TemporaryFolder()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val swift = HfModel.parse("unsloth/Qwen3.5-0.8B-GGUF:Q4_K_M")
    private val fake = FakeLlamaBro()
    private val testHub = TestHub()
    private val dao = FakeChatDao()
    private val settings by lazy {
        SettingsRepository(
            PreferenceDataStoreFactory.create(scope = scope) { File(folder.root, "settings.preferences_pb") },
        )
    }
    private val store by lazy { DocumentStore(File(folder.root, "documents")) }
    private val chats by lazy {
        ChatRepository(dao, ImageStore(File(folder.root, "images")), System::currentTimeMillis, documentStore = store)
    }

    /** Runs as a load starts, which waits for it. */
    @Volatile private var beforeLoad: suspend () -> Unit = {}
    private val host by lazy {
        ModelHost(
            fake.llamaBro,
            {
                beforeLoad()
                testHub.hub.installedModel(it)
            },
            scope,
        )
    }
    private val models by lazy { ModelRepository(testHub.hub, settings, FakeScheduler(), scope, host) }

    private fun unit(i: Int): FloatArray = FloatArray(4) { if (it == i) 1f else 0f }

    private suspend fun libraryOf(id: String, title: String, text: String): Library {
        val embedder = fake.llamaBro.loadModel(ModelSource.file("/e.gguf")) { task = ModelTask.Embedding() }
        fake.embeddings(unit(3)) // the library's probe
        val library =
            Library.open(FakeFileSystem(), "/$id".toPath(), embedder, EmbeddingFormat.None, Chunker(maxTokens = 64))
        fake.embeddings(unit(0))
        library.add(Document(id, title, text)).toList()
        return library
    }

    /** The long documents' indexes, over the fake engine's embedder. */
    private inner class Indexes : DocumentIndexes {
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

    private val indexes = Indexes()

    /** What says that a search of [name] began and hasn't ended. */
    private fun mark(name: String) = File(folder.root, "documents/searching/$name")

    /** Runs once, as the next reply ends and before the next question is looked at. */
    private var afterReply: () -> Unit = {}

    private val engine by lazy {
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
            callsTools = { _: ModelInfo -> true },
        )
    }

    @After fun stop() {
        tearDown(host) {
            scope.cancel()
            testHub.close()
        }
    }

    private suspend fun install() {
        testHub.install(swift)
        models.changed()
    }

    private suspend fun newChat(installed: Boolean = true): ChatEngine.ChatHandle {
        settings.setLastModel(swift.toString())
        if (installed) install()
        return engine.open(0)
    }

    /** A chat whose model is loaded: a draft's document is decided before it is taken. */
    private suspend fun loadedChat(): ChatEngine.ChatHandle =
        newChat().also { host.hold(swift, settings.settings.first().loadConfig).release() }

    private suspend fun draft(text: String = "Pets are allowed.", name: String = "Lease.pdf", pages: Int? = 2) =
        MessageDocument(store.save(text), name, pages)

    /** The engine's answers to one decision: how long the document is, and, when that fits, the whole prompt. */
    private fun counts(document: Int, prompt: Int? = null) {
        fake.raw(200, """{"tokens":${List(document) { 1 }}}""")
        if (prompt != null) fake.raw(200, """{"input_tokens":$prompt}""")
    }

    private suspend fun rows(chat: ChatEngine.ChatHandle): List<StoredMessage> =
        chats.messages(chat.chatId.value).first()

    private suspend fun answered(chat: ChatEngine.ChatHandle, count: Int) =
        eventually("$count answered") {
            chat.chatId.value != 0L &&
                rows(chat).count { it.kind == MessageKind.Assistant && it.state == MessageState.Done } == count
        }

    private fun asked(n: Int): List<String> =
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

    @Test fun aShortDocumentGoesWholeAfterTheWordsAndStaysInTheHistory() =
        runBlocking {
            val chat = newChat()
            counts(document = 4_096, prompt = 6_000)
            fake.reply { content("Yes.") }
            assertTrue(chat.send("Can I have a cat?", document = draft()))
            answered(chat, 1)
            val question = "Can I have a cat?\n\n--- PDF File: Lease.pdf ---\nPets are allowed."
            assertEquals(listOf(question), asked(0))
            assertEquals(true, rows(chat).first().document?.whole)
            assertEquals("the person's words alone", "Can I have a cat?", rows(chat).first().text)
            chat.close()

            val reopened = engine.open(chat.chatId.value)
            fake.reply { content("Two.") }
            assertTrue(reopened.send("How many?"))
            answered(reopened, 2)
            assertEquals(listOf(question, "Yes.", "How many?"), asked(1))
            reopened.close()
        }

    @Test fun aDocumentOverHalfTheContextIsSearchedAndSoIsOneThatLeavesNoRoomToReply() =
        runBlocking {
            for ((document, prompt) in listOf(4_097 to null, 10 to 6_145)) {
                val chat = newChat()
                counts(document, prompt)
                fake.reply { content("Yes [1].") }
                assertTrue(chat.send("Can I have a cat?", document = draft()))
                answered(chat, 1)
                assertEquals("$document of $prompt", false, rows(chat).first().document?.whole)
                assertEquals(DocumentLimits.searched(), chat.limit.value)
                chat.close()
            }
        }

    @Test fun aLongDocumentIsSearchedForLaterQuestionsTooInOneNumberedListWithTheLibrary() =
        runBlocking {
            val chat = newChat()
            eventually("the toggle is offered") { chat.useLibrary.value == false }
            chat.setUseLibrary(true).join()
            counts(document = 5_000)
            fake.reply { content("Yes [1], with a deposit [2].") }
            assertTrue(chat.send("Can I have a cat?", document = draft(pages = null)))
            answered(chat, 1)
            val passages = "[1] Lease.pdf\nPets are allowed.\n\n[2] Mine\nPets need a deposit."
            assertTrue(asked(0).single(), asked(0).single().contains(passages))
            assertTrue("its text isn't sent", "---" !in asked(0).single())
            assertFalse("no tool, which would number from [1] again", "\"tools\"" in fake.chatRequests[0])
            assertEquals(listOf(1, 2), rows(chat).last().sources.map { it.number })

            fake.reply { content("Still yes [1].") }
            assertTrue(chat.send("And a dog?"))
            answered(chat, 2)
            assertTrue(asked(1).last(), asked(1).last().contains(passages))
            chat.close()
        }

    private suspend fun assertNotTaken(chat: ChatEngine.ChatHandle, limit: Limit) {
        val document = draft()
        counts(document = 5_000)
        assertFalse(chat.send("Can I have a cat?", document = document))
        assertEquals(limit, chat.limit.value)
        assertTrue("the draft keeps it", store.draftFile(document.file).exists())
        assertEquals("nothing is stored", 0L, chat.chatId.value)
        eventually("the model is let go") { !engine.replying.value }
    }

    @Test fun aLongDocumentNothingCanSearchIsNotTakenAndTheDraftKeepsIt() =
        runBlocking {
            val chat = loadedChat()
            indexes.embedderHere = false
            val size =
                com.suhel.llamabro.demo.models.Format
                    .size(Catalog.embedder.modelBytes)
            assertNotTaken(chat, DocumentLimits.needsEmbedder(Catalog.embedder.realName, size))
            chat.close()
        }

    @Test fun aSearchThatFailsAnswersNothingUntilItIsTriedAgain() =
        runBlocking {
            val chat = newChat()
            indexes.broken = true
            counts(document = 5_000)
            assertTrue(chat.send("Can I have a cat?", document = draft()))
            eventually("the line") { chat.limit.value == DocumentLimits.notSearched() }
            assertEquals(listOf(MessageState.Held), rows(chat).map { it.state })
            assertEquals("the model wasn't asked", 0, fake.chatRequests.size)
            indexes.broken = false
            fake.reply { content("Yes [1].") }
            chat.regenerate(rows(chat).last().position + 1) // Try again
            answered(chat, 1)
            chat.close()
        }

    @Test fun aDocumentSentBeforeItsModelArrivesIsDecidedBeforeItIsAnswered() =
        runBlocking {
            val chat = newChat(installed = false)
            assertTrue(chat.send("Can I have a cat?", document = draft()))
            assertNotNull(rows(chat).single().document)
            assertEquals("not decided", null, rows(chat).single().document?.whole)
            counts(document = 10, prompt = 100)
            fake.reply { content("Yes.") }
            install()
            answered(chat, 1)
            assertEquals(true, rows(chat).first().document?.whole)
            assertTrue(asked(0).single().endsWith("Pets are allowed."))
            chat.close()
        }

    @Test fun aDocumentIsTakenBeforeItsModelIsLoadedAndDecidedAfter() =
        runBlocking {
            val chat = newChat()
            val loading = CompletableDeferred<Unit>()
            val load = CompletableDeferred<Unit>()
            beforeLoad = {
                loading.complete(Unit)
                load.await()
            }
            counts(document = 10, prompt = 100)
            fake.reply { content("Yes.") }
            val sent = async { chat.send("Can I have a cat?", document = draft()) }
            try {
                loading.await()
                assertTrue("it is stored before the load", chat.chatId.value != 0L)
                assertEquals(listOf(MessageState.Held), rows(chat).map { it.state })
                assertEquals("not decided", null, rows(chat).single().document?.whole)
            } finally {
                load.complete(Unit)
            }
            assertTrue(sent.await())
            answered(chat, 1)
            assertEquals(true, rows(chat).first().document?.whole)
            chat.close()
        }

    /**
     * Android can end the app for the memory a search takes, and then open the same chat again. Had that started the
     * search, it could have ended the app each time.
     */
    @Test fun aSearchTheAppEndedInWaitsForTryAgainAndLoadsNothing() =
        runBlocking {
            val chat = newChat(installed = false)
            assertTrue(chat.send("Can I have a cat?", document = draft()))
            val file = checkNotNull(rows(chat).single().document).file
            // the app ended in the middle: the process that marked it is gone
            mark(file).apply { parentFile?.mkdirs() }.createNewFile()
            install()
            eventually("the line") { chat.limit.value == DocumentLimits.notSearched() }
            models.changed() // anything else that would start what waits
            assertTrue("a message of its own starts nothing either", chat.send("Are you there?"))
            letAWrongActionLand()
            assertEquals("not even the chat's model loaded", 0, fake.openModels)
            assertEquals(RetryTarget.Held, chat.retryTarget())
            assertEquals(setOf(MessageState.Held), rows(chat).map { it.state }.toSet())
            assertEquals(emptyList<Boolean>(), indexes.marked)

            counts(document = 5_000)
            fake.reply { content("Yes [1].") }
            fake.reply { content("I am [1].") }
            chat.retryHeld()
            answered(chat, 2)
            assertEquals("each search was marked while it ran", listOf(true, true), indexes.marked)
            assertFalse("and no longer is", mark(file).exists())
            chat.close()
        }

    @Test fun aSearchesMarkGoesHoweverItEndsAndOnlyAnotherProcessTakesItForCutOff() =
        runBlocking {
            val name = "lease.txt"
            val nextProcess = DocumentStore(File(folder.root, "documents"))

            suspend fun whileMarked() {
                assertTrue(mark(name).exists())
                assertFalse("its own search", store.interrupted(listOf(name)))
                assertTrue(nextProcess.interrupted(listOf(name)))
            }
            store.searching(name) { whileMarked() }
            assertFalse("it ended well", mark(name).exists())
            runCatching { store.searching(name) { error("it broke") } }
            assertFalse("it failed", mark(name).exists())

            val begun = CompletableDeferred<Unit>()
            val stopped =
                launch(Dispatchers.Default) {
                    store.searching(name) {
                        begun.complete(Unit)
                        awaitCancellation()
                    }
                }
            begun.await()
            stopped.cancelAndJoin()
            assertFalse("it was stopped", mark(name).exists())

            store.searching(name) {
                store.searching(name) { }
                whileMarked() // the other one ended, and this one goes on
            }

            mark(name).createNewFile()
            assertTrue(store.interrupted(listOf("other.txt", name)))
            store.delete(listOf(name))
            assertFalse("the mark goes with the document", mark(name).exists())
            mark(name).createNewFile()
            store.deleteUnreferenced(setOf(name))
            assertTrue(mark(name).exists())
            store.deleteUnreferenced(emptySet())
            assertFalse("so does one a crash left", mark(name).exists())
        }

    @Test fun aSentDocumentIsAnsweredOnceItsEmbedderArrives() =
        runBlocking {
            val chat = newChat(installed = false)
            indexes.embedderHere = false
            assertTrue(chat.send("Can I have a cat?", document = draft()))
            counts(document = 5_000)
            install()
            eventually("the line") { chat.limit.value?.action == LimitAction.GetEmbedder }
            assertFalse("a new draft can be sent", chat.draftNeedsEmbedder.value)
            indexes.embedderHere = true
            counts(document = 5_000)
            fake.reply { content("Yes [1].") }
            testHub.install(Catalog.embedder.key)
            models.changed()
            answered(chat, 1)
            chat.close()
        }

    @Test fun aDocumentSentTwiceIsRefusedAndTheSentMessageKeepsItsText() =
        runBlocking {
            val chat = newChat(installed = false)
            val document = draft()
            assertTrue(chat.send("first", document = document))
            assertNotNull(runCatching { chat.send("second", document = document) }.exceptionOrNull())
            assertEquals(listOf("first"), rows(chat).map { it.text })
            assertTrue("the sent message still has its text", store.file(document.file).exists())
            assertEquals("Pets are allowed.", store.file(document.file).readText())
            assertFalse(store.draftFile(document.file).exists())
            chat.close()
        }

    @Test fun anEditKeepsTheDocumentAndHowItGoes() =
        runBlocking {
            val chat = newChat()
            counts(document = 10, prompt = 100)
            fake.reply { content("Yes.") }
            chat.send("Can I have a cat?", document = draft())
            answered(chat, 1)
            val document = rows(chat).first().document
            fake.reply { content("Also yes.") }
            chat.edit(0, "Can I have a dog?")
            eventually("answered again") { rows(chat).lastOrNull()?.text == "Also yes." }
            assertEquals(document, rows(chat).first().document)
            assertTrue(asked(1).single().startsWith("Can I have a dog?\n\n--- PDF File: Lease.pdf ---"))
            chat.close()
        }

    @Test fun aFailedDocumentsTryAgainKeepsTheReplyThatCameAfterIt() =
        runBlocking {
            val chat = newChat(installed = false)
            assertTrue(chat.send("first"))
            assertTrue(chat.send("second", document = draft()))
            indexes.broken = true
            fake.reply { content("First's answer.") }
            afterReply = { counts(document = 5_000) }
            install()
            eventually("the line") { chat.limit.value == DocumentLimits.notSearched() }
            assertEquals(listOf("first", "second", "First's answer."), rows(chat).map { it.text })
            assertEquals(RetryTarget.Held, chat.retryTarget())
            indexes.broken = false
            fake.reply { content("Second's answer.") }
            chat.retryHeld()
            answered(chat, 2)
            assertEquals(
                listOf("first", "second", "First's answer.", "Second's answer."),
                rows(chat).map { it.text },
            )
            chat.close()
        }

    /** The messages of the last prompt that was counted, as roles and words. */
    private fun counted(): List<Pair<String, String>> =
        Json
            .parseToJsonElement(fake.rawRequests.last { "messages" in it.body }.body)
            .jsonObject
            .getValue("messages")
            .jsonArray
            .map { it.jsonObject }
            .map { it.getValue("role").jsonPrimitive.content to it.getValue("content").jsonPrimitive.content }

    @Test fun whatIsCountedIsWhatIsSentWithARepliedQuestionsReplyWhereverItWasStored() =
        runBlocking {
            val chat = newChat(installed = false)
            assertTrue(chat.send("first"))
            assertTrue(chat.send("second", document = draft()))
            fake.reply { content("First's answer.") }
            fake.reply { content("Second's answer.") }
            afterReply = { counts(document = 10, prompt = 100) }
            install()
            answered(chat, 2)
            assertEquals(listOf("user", "assistant", "user"), counted().map { it.first })
            assertEquals("the turn is sent what was counted", counted().map { it.second }, asked(1))
            chat.close()
        }

    @Test fun aQuestionThatStillWaitsIsNotCountedWithADraft() =
        runBlocking {
            val chat = newChat()
            fake.reply { content("Yes.") }
            chat.send("first")
            answered(chat, 1)
            dao.append(
                dao.messagesOf(chat.chatId.value).first().copy(id = 0, text = "waits", state = "held"),
                now = 1,
                title = null,
            )
            counts(document = 5_000)
            indexes.embedderHere = false
            chat.send("third", document = draft())
            counts(document = 10, prompt = 100)
            chat.send("fourth", document = draft())
            assertEquals(listOf("user", "assistant", "user"), counted().map { it.first })
            assertTrue(counted().none { "waits" in it.second })
            chat.close()
        }

    @Test fun aLongTextIsCountedInSlicesAndNoFurtherThanItMustBe() =
        runBlocking {
            val chat = newChat()
            repeat(2) { counts(document = 3_000) }
            fake.reply { content("Yes [1].") }
            assertTrue(chat.send("What is it?", document = draft(text = "word ".repeat(20_000))))
            answered(chat, 1)
            val slices = fake.rawRequests.filter { "\"content\"" in it.body && "messages" !in it.body }
            assertEquals("past half the context after two", 2, slices.size)
            assertTrue(slices.all { it.body.length < 20_000 })
            assertEquals(false, rows(chat).first().document?.whole)
            chat.close()
        }

    @Test fun theEmbeddersArrivalTakesItsLineAwayAndADocumentsChangeTakesItsOwn() =
        runBlocking {
            val chat = loadedChat()
            indexes.embedderHere = false
            counts(document = 5_000)
            assertFalse(chat.send("What is it?", document = draft()))
            eventually("send waits") { chat.draftNeedsEmbedder.value }
            assertEquals(RetryTarget.Draft, chat.retryTarget())
            testHub.install(Catalog.embedder.key)
            models.changed()
            eventually("it is here") { chat.limit.value == null && !chat.draftNeedsEmbedder.value }

            counts(document = 5_000)
            assertFalse(chat.send("What is it?", document = draft()))
            eventually("send waits again") { chat.draftNeedsEmbedder.value }
            chat.forgetFailure()
            assertEquals(null, chat.limit.value)
            eventually("send no longer waits") { !chat.draftNeedsEmbedder.value }
            chat.close()
        }

    private companion object {
        /** Enough for one passage, which is all the fake embedder has a vector for. */
        const val SAMPLE = 40
    }
}
