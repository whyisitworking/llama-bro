package com.suhel.llamabro.demo.chat

import com.suhel.llamabro.chat.ChatEvent
import com.suhel.llamabro.demo.data.MessageState
import com.suhel.llamabro.demo.eventually
import com.suhel.llamabro.demo.letAWrongActionLand
import com.suhel.llamabro.hub.HfModel
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.CopyOnWriteArrayList

/** A chat whose screen is left, or is open twice: what was asked still happens, once and in order. */
class ChatLeavingTest : ChatTurnFixture() {
    private val other = HfModel.parse("unsloth/Qwen3.5-4B-GGUF:Q4_K_M")

    /** Every question asked of a model. */
    private val asked = CopyOnWriteArrayList<String>()

    /** Replies at once, but for [held], whose reply never ends by itself. */
    private fun answerAllBut(held: String) {
        streamer = { _, text, _, _ ->
            flow {
                asked += text
                emit(ChatEvent.ContentDelta("re: $text"))
                if (text == held) awaitCancellation()
            }
        }
    }

    private suspend fun FakeChatDao.texts(id: Long) = messagesOf(id).filter { it.kind != "switch" }.map { it.text }

    private suspend fun answered(chat: ChatEngine.ChatHandle, text: String) {
        assertTrue(chat.send(text))
        eventually("$text is answered") {
            rows(chat).lastOrNull()?.let { it.text == "re: $text" && it.state == MessageState.Done } == true
        }
        eventually("no turn under way") { !engine.replying.value }
    }

    @Test fun anEditIsKeptWhenItsChatIsLeftWhileTheReplyStops() =
        runBlocking {
            answerAllBut("first")
            val chat = newChat()
            assertTrue(chat.send("first"))
            eventually("it replies") { chat.streaming.value != null }
            val id = chat.chatId.value
            val saving = CompletableDeferred<Unit>()
            val save = CompletableDeferred<Unit>()
            dao.beforeUpdateMessage = {
                if (it.state == "stopped") {
                    saving.complete(Unit)
                    save.await()
                }
            }
            val edit = launch { chat.edit(0, "changed") }
            try {
                eventually("the edit stops the reply") { saving.isCompleted }
                chat.close()
                letAWrongActionLand()
            } finally {
                save.complete(Unit)
            }
            eventually("the edit is kept") { dao.texts(id) == listOf("changed") }
            edit.join()
            // nobody is there to answer it until the chat is open again
            letAWrongActionLand()
            assertEquals(listOf("first"), asked.toList())
            val reopened = engine.open(id)
            eventually("it is answered") { dao.texts(id) == listOf("changed", "re: changed") }
            reopened.close()
        }

    @Test fun aSwitchStoredAfterItsChatIsReopenedIsTheReopenedChatsToo() =
        runBlocking {
            answerAllBut("never")
            val chat = newChat()
            onPhone(other)
            answered(chat, "first")
            val id = chat.chatId.value
            val storing = CompletableDeferred<Unit>()
            val store = CompletableDeferred<Unit>()
            dao.beforeInsertMessage = {
                storing.complete(Unit)
                store.await()
            }
            chat.switchModel(other)
            val reopened =
                try {
                    eventually("the switch is being stored") { storing.isCompleted }
                    chat.close()
                    engine.open(id).also { letAWrongActionLand() }
                } finally {
                    dao.beforeInsertMessage = {}
                    store.complete(Unit)
                }
            eventually("the reopened chat is on the new model") { reopened.current.value == other }
            eventually("and so is the stored one") { chats.modelKey(id) == other.toString() }
            reopened.close()
        }

    @Test fun aLeftChatsLateMessageIsntTakenByTheReopenedChatsEdit() =
        runBlocking {
            answerAllBut("never")
            val left = newChat()
            answered(left, "first")
            val id = left.chatId.value
            left.close()
            val reopened = engine.open(id)
            eventually("its rows are read") { rows(reopened).size == 2 }
            val cut = holdTheCut()
            val edit = launch { reopened.edit(0, "changed") }
            eventually("the edit cuts") { cut.reached }
            // a voice message whose recording was still being finished is sent like this
            val late = async { left.send("late") }
            letAWrongActionLand()
            cut.release()
            edit.join()
            assertTrue(late.await())
            eventually("both are kept and answered, the edit first") {
                dao.texts(id) == listOf("changed", "re: changed", "late", "re: late")
            }
            assertEquals(listOf("first", "changed", "late"), asked.toList())
            reopened.close()
        }

    @Test fun aChatOpenTwiceAnswersAMessageOnce() =
        runBlocking {
            answerAllBut("second")
            val first = newChat()
            answered(first, "first")
            val again = engine.open(first.chatId.value)
            eventually("its rows are read") { rows(again).size == 2 && again.current.value == swift }
            assertTrue(first.send("second"))
            eventually("it is being answered") { "second" in asked }
            // a model that arrives has every open chat look for what waits
            onPhone(swift, other)
            letAWrongActionLand()
            assertEquals(listOf("first", "second"), asked.toList())
            assertTrue("the other screen says so too", again.busy.value)
            first.close()
            again.close()
        }

    @Test fun aStoppedMessageStaysStoppedInAChatOpenTwice() =
        runBlocking {
            answerAllBut("never")
            val first = newChat()
            answered(first, "first")
            val gate = CompletableDeferred<Unit>()
            assertTrue(engine.releaseModelIfIdle())
            slowLoad(gate)
            val again = engine.open(first.chatId.value)
            eventually("its rows are read") { rows(again).size == 2 && again.current.value == swift }
            try {
                assertTrue(first.send("second"))
                eventually("the model wakes") { first.busy.value }
                first.stop()
                eventually("the turn ended") { !first.busy.value }
                onPhone(swift, other)
                letAWrongActionLand()
                assertTrue("it isn't started again", !first.busy.value && !again.busy.value)
            } finally {
                gate.complete(Unit)
            }
            letAWrongActionLand()
            assertEquals(listOf("first"), asked.toList())
            first.close()
            again.close()
        }
}
