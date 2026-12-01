package com.suhel.llamabro.demo.data

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.suhel.llamabro.demo.chat.FakeChatDao
import com.suhel.llamabro.demo.data.db.ChatDao
import com.suhel.llamabro.demo.data.db.ChatDatabase
import com.suhel.llamabro.demo.data.db.ChatEntity
import com.suhel.llamabro.demo.data.db.ChatSummaryRow
import com.suhel.llamabro.demo.data.db.MessageEntity
import com.suhel.llamabro.demo.eventually
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.util.Collections

/** Creating a chat with its first message (D220), as Room does it and as the engine's tests' fake must. */
@RunWith(RobolectricTestRunner::class)
class ChatCreationContractTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val chat = ChatEntity(title = "Hi", createdAt = 5, updatedAt = 5, modelKey = "r/m:Q4", titleOpen = true)
    private val question = MessageEntity(chatId = 0, position = 0, kind = "user", text = "Hi", sentAt = 5)
    private val reply = question.copy(kind = "assistant", text = "Hello", modelKey = "r/other:Q8")

    /** Runs [check] on Room and on the fake. */
    private fun onBoth(check: suspend (ChatDao) -> Unit) =
        runBlocking {
            val db = Room.inMemoryDatabaseBuilder(context, ChatDatabase::class.java).build()
            try {
                check(db.chatDao())
            } finally {
                db.close()
            }
            check(FakeChatDao())
        }

    @Test fun bothStoreTheSameRows() {
        val stored = mutableListOf<Any?>()
        onBoth { dao ->
            for (first in listOf(question, reply)) {
                val made = dao.create(chat, first)
                stored.add(listOf(made, dao.chat(made.chatId), dao.messagesOf(made.chatId)))
            }
            stored.add(dao.summaries("").first())
        }
        val half = stored.size / 2
        assertEquals("Room's, then the fake's", stored.take(half), stored.drop(half))
    }

    @Test fun aReaderNeverSeesAChatWithoutItsFirstMessage() =
        onBoth { dao ->
            val seen: MutableList<List<ChatSummaryRow>> = Collections.synchronizedList(mutableListOf())
            runBlocking {
                val reader = launch(Dispatchers.Default) { dao.summaries("").collect { seen += it } }
                eventually("reading") { seen.isNotEmpty() }
                repeat(CHATS) { dao.create(chat, question) }
                eventually("the last chat is read") { seen.last().size == CHATS }
                reader.cancelAndJoin()
            }
            assertEquals("chats read with no message", 0, seen.sumOf { rows -> rows.count { it.lastState.isEmpty() } })
        }

    @Test fun aFailureStoresNeitherRow() =
        runBlocking {
            val db = Room.inMemoryDatabaseBuilder(context, ChatDatabase::class.java).build()
            try {
                val dao = db.chatDao()
                val taken = dao.create(chat, question)
                // the chat's row goes in, then the message's is refused: its id is another's
                assertStoresNothing(dao) { dao.create(chat, question.copy(id = taken.messageId)) }
            } finally {
                db.close()
            }
            val fake = FakeChatDao()
            fake.create(chat, question)
            assertStoresNothing(fake) {
                fake.beforeInsertMessage = { error("disk full") }
                fake.create(chat, question)
            }
        }

    private suspend fun assertStoresNothing(dao: ChatDao, create: suspend () -> Unit) {
        val before = dao.summaries("").first()
        val messages = dao.allMessages(before)
        assertNotNull("it fails", runCatching { create() }.exceptionOrNull())
        assertEquals("no chat", before, dao.summaries("").first())
        assertEquals("no message", messages, dao.allMessages(before))
        assertEquals("not even under the id the chat would have had", 0, dao.messagesOf(before.size + 1L).size)
    }

    private suspend fun ChatDao.allMessages(chats: List<ChatSummaryRow>) = chats.flatMap { messagesOf(it.id) }

    private companion object {
        const val CHATS = 50
    }
}
