package com.suhel.llamabro.demo.chat

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import com.suhel.llamabro.ModelSource
import com.suhel.llamabro.chat.ChatEvent
import com.suhel.llamabro.demo.data.ChatRepository
import com.suhel.llamabro.demo.data.ImageStore
import com.suhel.llamabro.demo.data.MessageKind
import com.suhel.llamabro.demo.data.MessageState
import com.suhel.llamabro.demo.data.NewMessage
import com.suhel.llamabro.demo.data.SettingsRepository
import com.suhel.llamabro.demo.data.StoredMessage
import com.suhel.llamabro.demo.eventually
import com.suhel.llamabro.demo.letAWrongActionLand
import com.suhel.llamabro.demo.models.FakeScheduler
import com.suhel.llamabro.demo.models.ModelRepository
import com.suhel.llamabro.demo.models.NotOnPhone
import com.suhel.llamabro.demo.models.TestHub
import com.suhel.llamabro.demo.models.installedModel
import com.suhel.llamabro.demo.tearDown
import com.suhel.llamabro.hub.HfModel
import com.suhel.llamabro.testing.FakeLlamaBro
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/**
 * A turn's life as one job: the load and the reply, stopped, waited for, released (the engine's set-up as
 * ChatEngineTest's).
 */
class ChatEngineTurnTest {
    @get:Rule val folder = TemporaryFolder()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    private val swift = HfModel.parse("unsloth/Qwen3.5-0.8B-GGUF:Q4_K_M")

    private val fake = FakeLlamaBro()
    private val testHub = TestHub()
    private val hub get() = testHub.hub
    private val dao = FakeChatDao()
    private val settings by lazy {
        SettingsRepository(
            PreferenceDataStoreFactory.create(scope = scope) { File(folder.root, "settings.preferences_pb") },
        )
    }
    private val chats by lazy {
        ChatRepository(
            dao,
            ImageStore(File(folder.root, "images")),
            System::currentTimeMillis,
        )
    }

    /** Where a load finds its files: the hub's installed copy, unless a test holds the load back ([slowLoad]). */
    private var onSource: suspend (HfModel) -> ModelSource = { hub.installedModel(it) }
    private val host by lazy { ModelHost(fake.llamaBro, { onSource(it) }, scope) }
    private val models by lazy { ModelRepository(hub, settings, FakeScheduler(), scope, host) }

    private var streamer: Streamer? = null
    private val engine by lazy {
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

    private fun onPhone(vararg keys: HfModel) {
        testHub.install(*keys)
        models.changed()
    }

    private fun rows(handle: ChatEngine.ChatHandle): List<StoredMessage> = handle.messages.value

    private fun reply(text: String) =
        fake.reply {
            content(text)
            timings(promptTokens = 10, predictedTokens = 20)
        }

    private suspend fun newChat(): ChatEngine.ChatHandle {
        settings.setLastModel(swift.toString())
        onPhone(swift)
        return engine.open(0)
    }

    /** An edit's or a regenerate's cut, held at the database until [release]; [reached] once it waits there. */
    private class HeldCut {
        private val waiting = CompletableDeferred<Unit>()
        private val gate = CompletableDeferred<Unit>()
        val reached: Boolean get() = waiting.isCompleted

        suspend fun hold() {
            waiting.complete(Unit)
            gate.await()
        }

        fun release() = gate.complete(Unit)
    }

    private fun holdTheCut(): HeldCut = HeldCut().also { cut -> dao.beforeDeleteFrom = { cut.hold() } }

    /** A load that waits for [gate]: the model stays waking until the test opens it. */
    private fun slowLoad(gate: CompletableDeferred<Unit>) {
        onSource = {
            gate.await()
            hub.installedModel(it)
        }
    }

    @Test fun stopWhileTheModelWakesEndsTheTurnAndKeepsTheMessageHeld() =
        runBlocking {
            val gate = CompletableDeferred<Unit>()
            slowLoad(gate)
            reply("never")
            val chat = newChat()
            try {
                chat.send("go", emptyList())
                eventually("waking") { chat.busy.value && host.state.value is HostState.Waking }
                chat.stop()
                eventually("the turn ended") { !chat.busy.value }
                // the question waits for its model; no reply row was made, so none is left streaming
                assertEquals(listOf(MessageKind.User), rows(chat).map { it.kind })
                assertEquals(MessageState.Held, rows(chat).single().state)
                assertNull(chat.streaming.value)
            } finally {
                gate.complete(Unit)
            }
        }

    @Test fun stopWhileTheModelWakesAlsoEndsAPumpQueuedBehindTheTurn() =
        runBlocking {
            val gate = CompletableDeferred<Unit>()
            slowLoad(gate)
            reply("never")
            settings.setLastModel(swift.toString())
            onPhone(swift)
            // a chat that exists, so its id is known while the send is paused: a new chat's is known only once its
            // first message is stored (ChatEngineCreationTest pauses that one)
            val earlier = NewMessage(MessageKind.User, "earlier")
            val chat = engine.open(chats.createChat(swift.toString(), earlier).chatId)
            eventually("open") { chat.current.value == swift && rows(chat).map { it.text } == listOf("earlier") }
            val stored = CompletableDeferred<Unit>()
            val sendGoesOn = CompletableDeferred<Unit>()
            dao.afterInsertMessage = {
                stored.complete(Unit)
                sendGoesOn.await()
            }
            try {
                // the send's row is stored but its pump not yet asked for: a model that arrives answers the row first
                val send = async { chat.send("go", emptyList()) }
                stored.await()
                onPhone(swift, HfModel.parse("unsloth/Qwen3.5-4B-GGUF:Q4_K_M"))
                eventually("waking") { chat.busy.value && host.state.value is HostState.Waking }
                // the send's own pump now waits behind the turn
                sendGoesOn.complete(Unit)
                assertTrue(send.await())
                chat.stop()
                eventually("the turn ended") { !chat.busy.value }
                // the queued pump, or one the library change asks for after the Stop, would start the held message's
                // turn again, waking the model for good
                letAWrongActionLand()
                assertFalse(chat.busy.value)
                assertEquals(
                    listOf("earlier" to MessageState.Done, "go" to MessageState.Held),
                    rows(chat).map { it.text to it.state },
                )
            } finally {
                // before runBlocking waits for the send, which can't be cancelled while it stores its row
                sendGoesOn.complete(Unit)
                gate.complete(Unit)
            }
        }

    @Test fun stopWhileAReplyStreamsGoesOnToTheNextHeldMessageAndNeverBackToTheStoppedOne() =
        runBlocking {
            val asked = mutableListOf<String>()
            streamer = { _, text, _, _ ->
                synchronized(asked) { asked += text }
                flow {
                    if (text == "one") {
                        emit(ChatEvent.ContentDelta("slow"))
                        delay(60_000)
                    } else {
                        emit(ChatEvent.ContentDelta("second"))
                    }
                }
            }
            // the model isn't on the phone yet, so both messages are taken and held
            settings.setLastModel(swift.toString())
            val chat = engine.open(0)
            assertTrue(chat.send("one", emptyList()))
            assertTrue(chat.send("two", emptyList()))
            eventually("both held") { rows(chat).count { it.state == MessageState.Held } == 2 }
            onPhone(swift)
            eventually("streaming") { chat.streaming.value?.text == "slow" }
            chat.stop()
            eventually("the next one answered") {
                rows(chat).map { it.text to it.state } ==
                    listOf(
                        "one" to MessageState.Done,
                        "two" to MessageState.Done,
                        "slow" to MessageState.Stopped,
                        "second" to MessageState.Done,
                    )
            }
            eventually("every turn ended") { !engine.replying.value }
            // a model that arrives pumps again: the stopped message's turn must not start over
            val deep = HfModel.parse("unsloth/Qwen3.5-4B-GGUF:Q4_K_M")
            onPhone(swift, deep)
            models.library.first { lib -> lib.any { it.key == deep } }
            letAWrongActionLand()
            assertEquals(listOf("one", "two"), synchronized(asked) { asked.toList() })
            assertEquals(4, rows(chat).size)
        }

    @Test fun editWhileTheModelWakesWaitsForTheLoadAndAnswersOnce() =
        runBlocking {
            val gate = CompletableDeferred<Unit>()
            slowLoad(gate)
            reply("the answer")
            val chat = newChat()
            try {
                chat.send("go", emptyList())
                eventually("waking") { chat.busy.value && host.state.value is HostState.Waking }
                chat.edit(0, "changed")
                eventually("edited") { rows(chat).map { it.text } == listOf("changed") }
            } finally {
                gate.complete(Unit)
            }
            eventually(
                "answered",
            ) { rows(chat).any { it.kind == MessageKind.Assistant && it.state == MessageState.Done } }
            // a second, stale turn would hold a turn open past the answer
            eventually("every turn ended") { !engine.replying.value }
            // the pump reads the rows between turns with nothing under way, so a stale turn may still be on its way
            letAWrongActionLand()
            assertEquals(listOf("changed", "the answer"), rows(chat).map { it.text })
            assertEquals(1, fake.chatRequests.size)
        }

    @Test fun theModelIsReleasedOnlyWhenNoTurnIsUnderWay() =
        runBlocking {
            streamer = { _, _, _, _ ->
                flow {
                    emit(ChatEvent.ContentDelta("slow"))
                    delay(60_000)
                }
            }
            val chat = newChat()
            chat.send("go", emptyList())
            eventually("streaming") { chat.streaming.value?.text == "slow" }
            assertFalse(engine.releaseModelIfIdle())
            assertTrue(host.state.value is HostState.Ready)
            chat.stop()
            eventually("idle") { !chat.busy.value }
            assertTrue(engine.releaseModelIfIdle())
            assertEquals(HostState.Idle, host.state.value)
        }

    @Test fun aChatAnswersAgainAfterItsModelWasReleased() =
        runBlocking {
            reply("First.")
            val chat = newChat()
            chat.send("Hi", emptyList())
            eventually("first reply") { rows(chat).count { it.state == MessageState.Done } == 2 }
            // the app went to the background (or the person unloaded it): the next send loads the model again
            assertTrue(engine.releaseModelIfIdle())
            reply("Second.")
            chat.send("Again", emptyList())
            eventually("second reply, or a failure") {
                rows(chat).count { it.kind == MessageKind.Assistant && it.state != MessageState.Streaming } == 2
            }
            assertEquals("Second.", rows(chat).last().text)
            assertEquals(MessageState.Done, rows(chat).last().state)
        }

    @Test fun aTurnWaitsForTheRecoveryOfStaleReplies() =
        runBlocking {
            val recovered = CompletableDeferred<Unit>()
            val waiting = CompletableDeferred<Unit>()
            reply("hi")
            settings.setLastModel(swift.toString())
            onPhone(swift)
            val chat =
                ChatEngine(chats, host, models, settings, System::currentTimeMillis, scope, beforeTurn = {
                    waiting.complete(Unit)
                    recovered.await()
                }).open(0)
            chat.send("go", emptyList())
            eventually("the turn waits for the recovery") { waiting.isCompleted }
            assertTrue(rows(chat).none { it.kind == MessageKind.Assistant })
            recovered.complete(Unit)
            eventually(
                "answered",
            ) { rows(chat).any { it.kind == MessageKind.Assistant && it.state == MessageState.Done } }
        }

    @Test fun deletingAChatFromElsewhereStopsItsReplyFirst() =
        runBlocking {
            // the drawer deletes a chat whose reply streams: the reply reads the chat's pictures until it ends (D87)
            var ended = false
            streamer = { _, _, _, _ ->
                flow {
                    try {
                        emit(ChatEvent.ContentDelta("slow"))
                        delay(60_000)
                    } finally {
                        ended = true
                    }
                }
            }
            val chat = newChat()
            chat.send("go", emptyList())
            eventually("streaming") { chat.streaming.value?.text == "slow" }
            val id = chat.chatId.value
            engine.delete(id).join()
            assertTrue("the reply ended before the chat went", ended)
            assertNull(chats.modelKey(id))
            eventually("idle") { !chat.busy.value }
        }

    @Test fun deletingAChatWithAnotherMessageHeldStartsNoAnswerToIt() =
        runBlocking {
            // two questions wait for the model; the first one's reply streams when the chat is deleted: the pump must
            // not go on to answer the second, whose pictures and recordings the delete is removing (D87)
            val calls =
                java.util.concurrent.atomic
                    .AtomicInteger()
            streamer = { _, _, _, _ ->
                calls.incrementAndGet()
                flow {
                    emit(ChatEvent.ContentDelta("slow"))
                    delay(60_000)
                }
            }
            settings.setLastModel(swift.toString())
            val chat = engine.open(0)
            eventually("the model is known") { chat.current.value == swift }
            assertTrue(chat.send("one", emptyList()))
            assertTrue(chat.send("two", emptyList()))
            onPhone(swift)
            eventually("streaming") { chat.streaming.value?.text == "slow" }
            val id = chat.chatId.value
            engine.delete(id).join()
            assertNull(chats.modelKey(id))
            eventually("idle") { !chat.busy.value }
            // a turn the delete failed to stop could start in the pump's gap between turns, after replying went false
            eventually("no turn under way") { !engine.replying.value }
            letAWrongActionLand()
            assertEquals("no answer started after the delete", 1, calls.get())
        }

    @Test fun editingTheFirstOfTwoHeldMessagesAnswersOnlyTheEdit() =
        runBlocking {
            // two questions wait for the model; the first one's reply streams when the first is edited: its turn had
            // made its reply row, so a pump that went on would start the second, which the edit is cutting away
            val asked = java.util.concurrent.CopyOnWriteArrayList<String>()
            streamer = { _, text, _, _ ->
                asked += text
                flow {
                    emit(ChatEvent.ContentDelta("re: $text"))
                    if (text != "changed") delay(60_000)
                }
            }
            settings.setLastModel(swift.toString())
            val chat = engine.open(0)
            eventually("the model is known") { chat.current.value == swift }
            assertTrue(chat.send("one", emptyList()))
            assertTrue(chat.send("two", emptyList()))
            onPhone(swift)
            eventually("streaming") { chat.streaming.value?.text == "re: one" }
            val cut = holdTheCut()
            chat.edit(0, "changed")
            // the edit cuts only once it holds the turn: by then the stopped turn's pump has gone on, or given way
            eventually("the edit cuts (a pump that went on to the next message holds the turn)") { cut.reached }
            assertEquals(listOf("one"), asked.toList())
            cut.release()
            eventually("the edit answered") {
                assertFalse("the cut message was answered: $asked", "two" in asked)
                rows(chat).map { it.text } == listOf("changed", "re: changed") &&
                    rows(chat).last().state == MessageState.Done
            }
            eventually("no turn under way") { !engine.replying.value }
            letAWrongActionLand()
            assertEquals(listOf("one", "changed"), asked.toList())
        }

    @Test fun aSendWhileAnEditCutsWaitsForItAndLandsAfterTheEdit() =
        runBlocking {
            reply("First.")
            val chat = newChat()
            assertTrue(chat.send("first", emptyList()))
            eventually("answered") { rows(chat).count { it.state == MessageState.Done } == 2 }
            reply("Edited.")
            reply("Second.")
            val cut = holdTheCut()
            chat.edit(0, "changed")
            eventually("the edit cuts") { cut.reached }
            // stored now, the message would sit after the rows the cut is removing, and go with them: it waits
            val sent = async { chat.send("second", emptyList()) }
            letAWrongActionLand()
            assertFalse("the send waits for the edit", sent.isCompleted)
            cut.release()
            assertTrue("the send is taken once the edit is done", sent.await())
            eventually("both answered") {
                rows(chat).map { it.text } == listOf("changed", "Edited.", "second", "Second.") &&
                    rows(chat).all { it.state == MessageState.Done }
            }
        }

    @Test fun aSendWaitingForAReplyIsTakenWhenItsChatClosesOnceTheReplyIsSaved() =
        runBlocking {
            val replying = CompletableDeferred<Unit>()
            streamer = { convo, text, media, options ->
                if (text == "changed") {
                    flow {
                        replying.complete(Unit)
                        awaitCancellation()
                    }
                } else {
                    sdkStream(convo, text, media, options)
                }
            }
            reply("First.")
            val chat = newChat()
            assertTrue(chat.send("first", emptyList()))
            eventually("answered") { rows(chat).count { it.state == MessageState.Done } == 2 }
            val cut = holdTheCut()
            chat.edit(0, "changed")
            eventually("the edit cuts") { cut.reached }
            val sent = async(start = CoroutineStart.UNDISPATCHED) { chat.send("second", emptyList()) }
            // runs on the handle's one thread after the send, which by then waits for the edit
            chat.voiceChat()
            cut.release()
            eventually("the edit is being answered") { replying.isCompleted }
            letAWrongActionLand()
            assertFalse("the send waits for the edit's reply", sent.isCompleted)

            // the chat closes, and its stopped reply takes a while to save: until then its turn isn't over
            val saving = CompletableDeferred<Unit>()
            val save = CompletableDeferred<Unit>()
            dao.beforeUpdateMessage = {
                if (it.state == "stopped") {
                    saving.complete(Unit)
                    save.await()
                }
            }
            try {
                chat.close()
                eventually("the stopped reply is being saved") { saving.isCompleted }
                letAWrongActionLand()
            } finally {
                save.complete(Unit)
            }
            assertTrue("the message is taken", sent.await())
            val stored = chats.messages(chat.chatId.value).first()
            assertEquals(listOf("changed", "", "second"), stored.map { it.text })
            assertEquals(MessageState.Held, stored.last().state)
        }

    /** A chat with one answered message, and its id. */
    private suspend fun answeredChat(): ChatEngine.ChatHandle {
        reply("First.")
        val chat = newChat()
        assertTrue(chat.send("first", emptyList()))
        eventually("answered") { rows(chat).count { it.state == MessageState.Done } == 2 }
        eventually("no turn under way") { !engine.replying.value }
        return chat
    }

    /** Leaves the chat while [rewrite] is between its cut and what takes the cut rows' place, held by [hold]. */
    private fun leavingDuring(rewrite: ChatEngine.ChatHandle.() -> Unit, hold: (suspend () -> Unit) -> Unit) =
        runBlocking {
            val chat = answeredChat()
            val id = chat.chatId.value
            val before = dao.messagesOf(id)
            val reached = CompletableDeferred<Unit>()
            val gate = CompletableDeferred<Unit>()
            hold {
                reached.complete(Unit)
                gate.await()
            }
            try {
                chat.rewrite()
                eventually("the rewrite is under way") { reached.isCompleted }
                chat.close()
                letAWrongActionLand()
            } finally {
                gate.complete(Unit)
            }
            eventually("nothing is lost") { dao.messagesOf(id) == before }
        }

    @Test fun leavingTheChatDuringAnEditKeepsTheMessageAndItsReply() =
        leavingDuring({ edit(0, "changed") }) { dao.beforeInsertMessage = it }

    @Test fun leavingTheChatDuringARegenerateKeepsTheReply() =
        leavingDuring({ regenerate(1) }) { hold -> dao.beforeUpdateMessage = { hold() } }

    private suspend fun eventuallyAnswersSecond(reopened: ChatEngine.ChatHandle) =
        eventually("the held message is answered") {
            rows(reopened).lastOrNull()?.let { it.text == "Second." && it.state == MessageState.Done } == true
        }

    @Test fun aReopenedChatWhoseModelIsLookedUpSlowlyAnswersItsHeldMessage() =
        runBlocking {
            val chat = answeredChat()
            chat.close()
            assertTrue(chat.send("second", emptyList()))
            reply("Second.")
            val lookup = CompletableDeferred<Unit>()
            dao.beforeChat = { lookup.await() }
            val reopened = engine.open(chat.chatId.value)
            eventually("its rows are read") { rows(reopened).size == 3 }
            // the library has had time to arrive, before the model is known
            letAWrongActionLand()
            lookup.complete(Unit)
            eventuallyAnswersSecond(reopened)
        }

    @Test fun aMessageStoredAfterItsChatIsReopenedIsAnsweredThere() =
        runBlocking {
            val chat = answeredChat()
            val inserting = CompletableDeferred<Unit>()
            val insert = CompletableDeferred<Unit>()
            dao.beforeInsertMessage = {
                inserting.complete(Unit)
                insert.await()
            }
            val sent = async { chat.send("second", emptyList()) }
            val reopened =
                try {
                    eventually("the message is being stored") { inserting.isCompleted }
                    chat.close()
                    reply("Second.")
                    engine.open(chat.chatId.value).also {
                        eventually("its rows are read") { rows(it).size == 2 && it.current.value == swift }
                        // its first look, with nothing held yet
                        letAWrongActionLand()
                    }
                } finally {
                    // the reply's row is inserted too
                    dao.beforeInsertMessage = {}
                    insert.complete(Unit)
                }
            assertTrue(sent.await())
            eventuallyAnswersSecond(reopened)
            letAWrongActionLand()
            assertEquals("answered once", 2, fake.chatRequests.size)
        }

    @Test fun aChatDeletedFromTheDrawerTakesNoMoreMessages() =
        runBlocking {
            // the drawer deletes the chat on screen: its handle must not write to the deleted id, whose rows the
            // database refuses (a foreign key), nor edit, ask again or continue in it
            reply("one")
            val chat = newChat()
            assertTrue(chat.send("first", emptyList()))
            eventually(
                "answered",
            ) { rows(chat).any { it.kind == MessageKind.Assistant && it.state == MessageState.Done } }
            val id = chat.chatId.value
            engine.delete(id).join()
            assertFalse("the deleted chat refuses the message", chat.send("second", emptyList()))
            chat.edit(0, "edited")
            chat.regenerate(1)
            chat.continueReply(1)
            // these refuse on the handle's own scope and change no state when they do: there is nothing to wait on
            letAWrongActionLand()
            assertTrue(chats.messages(id).first().isEmpty())
            assertEquals(1, fake.chatRequests.size)
        }

    @Test fun aModelGoneSinceItWasChosenSaysSoInsteadOfTryAgain() =
        runBlocking {
            val chat = newChat()
            eventually("named") { chat.name.value.isNotEmpty() }
            // its files go, and the library hasn't been read again: the load finds it gone
            assertTrue(hub.delete(swift))
            chat.send("hi", emptyList())
            eventually("the line") { chat.limit.value != null }
            assertEquals(Limits.modelGone(chat.name.value), chat.limit.value)
            assertEquals(Limits.modelGone("Seer"), Limits.forLoadFailure("Seer", NotOnPhone(swift)))
        }
}
