package com.suhel.llamabro.demo.data

import android.content.Context
import android.database.sqlite.SQLiteConstraintException
import android.database.sqlite.SQLiteDatabase
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.suhel.llamabro.demo.data.db.ChatDatabase
import com.suhel.llamabro.demo.data.db.ChatEntity
import com.suhel.llamabro.demo.data.db.MessageEntity
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.File

/** D220 in SQLite itself: a chat and its first message are one, a person's title stays, and the upgrade to version 9. */
@RunWith(RobolectricTestRunner::class)
class ChatTitleStorageTest {
    @get:Rule val folder = TemporaryFolder()
    private val context: Context = ApplicationProvider.getApplicationContext()
    private var now = 100L

    private fun withChats(test: suspend (ChatDatabase, ChatRepository) -> Unit) =
        runBlocking {
            val db = Room.inMemoryDatabaseBuilder(context, ChatDatabase::class.java).build()
            try {
                test(db, ChatRepository(db.chatDao(), ImageStore(File(folder.root, "images")), { now }))
            } finally {
                db.close()
            }
        }

    private suspend fun ChatRepository.start(text: String) =
        createChat("r/m:Q4", NewMessage(MessageKind.User, text)).chatId

    private suspend fun ChatRepository.answer(chatId: Long, text: String, state: MessageState = MessageState.Done) =
        append(chatId, NewMessage(MessageKind.Assistant, text, modelKey = "r/m:Q4", state = state))

    @Test fun aFirstMessageThatCantBeStoredLeavesNoChat() =
        withChats { db, chats ->
            val taken = chats.createChat("r/m:Q4", NewMessage(MessageKind.User, "Hi")).messageId
            val twin = MessageEntity(id = taken, chatId = 0, position = 0, kind = "user", text = "again", sentAt = 1)
            val chat = ChatEntity(title = "again", createdAt = 1, updatedAt = 1, modelKey = "r/m:Q4")
            assertThrows(SQLiteConstraintException::class.java) { runBlocking { db.chatDao().create(chat, twin) } }
            assertEquals(listOf("Hi"), chats.chats().first().map { it.title })
        }

    @Test fun aNewChatIsTitledByItsFirstMessageUntilTheModelTitlesIt() =
        withChats { db, chats ->
            val id = chats.start("Plan my week\nwith two runs")
            assertEquals("Plan my week", db.chatDao().chat(id)!!.title)
            now = 200
            chats.writeTitle(id, "Weekly plan with runs")
            val chat = db.chatDao().chat(id)!!
            assertEquals("Weekly plan with runs", chat.title)
            assertEquals("a title doesn't move the chat in the list", 100L, chat.updatedAt)
            chats.writeTitle(id, "Another one")
            assertEquals("it is written once", "Weekly plan with runs", db.chatDao().chat(id)!!.title)
        }

    @Test fun aRenameStaysEvenWithTheSameWords() =
        withChats { db, chats ->
            val id = chats.start("Plan my week")
            chats.answer(id, "Sure.")
            chats.rename(id, "Plan my week")
            assertNull("the model isn't asked", chats.exchangeToTitle(id))
            chats.writeTitle(id, "Weekly plan")
            assertEquals("Plan my week", db.chatDao().chat(id)!!.title)
        }

    @Test fun aTitleForADeletedChatWritesNothing() =
        withChats { db, chats ->
            val id = chats.start("Plan my week")
            chats.delete(id)
            chats.writeTitle(id, "Weekly plan")
            assertNull(db.chatDao().chat(id))
        }

    @Test fun anEditOfTheFirstMessageRetitlesTheChatWhileItsTitleIsOpen() =
        withChats { db, chats ->
            val open = chats.start("Plan my week")
            chats.append(open, NewMessage(MessageKind.User, "a second question"))
            assertEquals("a later message doesn't", "Plan my week", db.chatDao().chat(open)!!.title)
            chats.truncateFrom(open, 0)
            chats.append(open, NewMessage(MessageKind.User, "Plan my month"))
            assertEquals("Plan my month", db.chatDao().chat(open)!!.title)

            val titled = chats.start("Plan my day")
            chats.writeTitle(titled, "A calm day")
            chats.truncateFrom(titled, 0)
            chats.append(titled, NewMessage(MessageKind.User, "Plan my night"))
            assertEquals("A calm day", db.chatDao().chat(titled)!!.title)
        }

    @Test fun theTitleIsMadeFromTheFirstFinishedReplyAndItsQuestion() =
        withChats { _, chats ->
            val id = chats.start("first")
            assertNull("no reply yet", chats.exchangeToTitle(id))
            chats.answer(id, "half", MessageState.Stopped)
            chats.append(id, NewMessage(MessageKind.User, "second"))
            chats.answer(id, "")
            assertNull("none finished with words", chats.exchangeToTitle(id))
            chats.append(id, NewMessage(MessageKind.User, "third"))
            chats.answer(id, "cut short", MessageState.Cut)
            chats.append(id, NewMessage(MessageKind.User, "fourth"))
            chats.answer(id, "a later reply")
            assertEquals(Exchange("third", "cut short"), chats.exchangeToTitle(id))
            chats.closeTitle(id)
            assertNull("closed", chats.exchangeToTitle(id))
        }

    @Test fun aReplyToMessagesHeldTogetherGoesWithItsOwnQuestion() =
        withChats { _, chats ->
            suspend fun heldTogether(firstReply: MessageState): Long {
                val id = chats.start("one")
                chats.append(id, NewMessage(MessageKind.User, "two"))
                chats.append(id, NewMessage(MessageKind.User, "three"))
                chats.answer(id, "to one", firstReply)
                chats.answer(id, "to two")
                return id
            }
            assertEquals(Exchange("one", "to one"), chats.exchangeToTitle(heldTogether(MessageState.Done)))
            assertEquals(Exchange("two", "to two"), chats.exchangeToTitle(heldTogether(MessageState.Stopped)))
        }

    @Test fun aQuestionWithNoWordsIsNamedInThePrompt() =
        withChats { _, chats ->
            val clip = NewVoice("a.wav", 1_000, emptyList())

            suspend fun exchange(first: NewMessage): Exchange? {
                val id = chats.createChat("r/m:Q4", first).chatId
                chats.answer(id, "An answer.")
                return chats.exchangeToTitle(id)
            }
            assertEquals("Voice message", exchange(NewMessage(MessageKind.User, "", voice = clip))?.question)
            assertEquals("Image", exchange(NewMessage(MessageKind.User, "", listOf("a.jpg")))?.question)
            assertEquals("its caption", exchange(NewMessage(MessageKind.User, "its caption", voice = clip))?.question)
        }

    @Test fun aChatThatStartsWithAReplyIsAVoiceMessage() =
        withChats { db, chats ->
            val id = chats.createChat("r/m:Q4", NewMessage(MessageKind.Assistant, "Hello!")).chatId
            assertEquals("Voice message", db.chatDao().chat(id)!!.title)
            assertEquals(Exchange("Voice message", "Hello!"), chats.exchangeToTitle(id))
        }

    /** A version 8 database as the app exported it, filled by [fill], then opened by Room, which migrates it. */
    private fun upgradedFrom8(fill: (SQLiteDatabase) -> Unit): ChatDatabase {
        val file = File(folder.root, "chats.db")
        val schema = File("schemas/com.suhel.llamabro.demo.data.db.ChatDatabase/8.json").readText()
        val database =
            Json
                .parseToJsonElement(schema)
                .jsonObject
                .getValue("database")
                .jsonObject
        SQLiteDatabase.openOrCreateDatabase(file, null).use { old ->
            for (entity in database.getValue("entities").jsonArray.map { it.jsonObject }) {
                val table = entity.getValue("tableName").jsonPrimitive.content
                val indices = entity["indices"]?.jsonArray.orEmpty().map { it.jsonObject }
                for (made in listOf(entity) + indices) {
                    old.execSQL(
                        made
                            .getValue("createSql")
                            .jsonPrimitive.content
                            .replace("\${TABLE_NAME}", table),
                    )
                }
            }
            database.getValue("setupQueries").jsonArray.forEach { old.execSQL(it.jsonPrimitive.content) }
            old.version = 8
            fill(old)
        }
        return Room.databaseBuilder(context, ChatDatabase::class.java, file.path).build()
    }

    @Test fun theUpgradeDeletesOnlyUntouchedEmptyChats() =
        runBlocking {
            fun SQLiteDatabase.chat(id: Int, title: String, sampling: String? = null, useLibrary: Int = 0) =
                execSQL(
                    "INSERT INTO chats (id, title, createdAt, updatedAt, modelKey, sampling, useLibrary) " +
                        "VALUES (?, ?, 1, 2, 'r/m:Q4', ?, ?)",
                    arrayOf<Any?>(id, title, sampling, useLibrary),
                )

            fun SQLiteDatabase.message(chat: Int, kind: String, text: String, position: Int = 0) =
                execSQL(
                    "INSERT INTO messages (chatId, position, kind, text, images, sentAt, state) " +
                        "VALUES (?, ?, ?, ?, '', 2, 'done')",
                    arrayOf<Any?>(chat, position, kind, text),
                )
            val db =
                upgradedFrom8 { old ->
                    old.chat(1, "New chat")
                    old.chat(2, "New chat")
                    old.message(2, "switch", "Switched to Qwen3.5 4B")
                    old.chat(3, "New chat", useLibrary = 1)
                    old.chat(4, "My notes")
                    old.chat(5, "New chat", sampling = "temperature=0.2")
                    old.chat(6, "New chat")
                    old.message(6, "user", "New chat")
                    old.chat(7, "New chat")
                    old.message(7, "assistant", "a reply with no question")
                    old.chat(8, "Plan my week")
                    old.message(8, "user", "Plan my week")
                    old.message(8, "assistant", "Sure.", position = 1)
                }
            try {
                val dao = db.chatDao()
                val left = dao.summaries("").first().associate { it.id to it.title }
                assertEquals(
                    "gone: the empty ones still called New chat, with no sampling of their own (1, 2, 3)",
                    mapOf(
                        4L to "My notes",
                        5L to "New chat",
                        6L to "New chat",
                        7L to "New chat",
                        8L to "Plan my week",
                    ),
                    left,
                )
                assertEquals("their dividers went with them", emptyList<MessageEntity>(), dao.messagesOf(2))
                assertEquals(2, dao.messagesOf(8).size)
                assertEquals("temperature=0.2", dao.chat(5)!!.sampling)
                assertTrue("the kept empty one takes its first message's words", dao.chat(5)!!.titleOpen)
                for (id in listOf(4L, 6L, 7L, 8L)) assertFalse("chat $id keeps its title", dao.chat(id)!!.titleOpen)

                val chats = ChatRepository(dao, ImageStore(File(folder.root, "images")), { now })
                chats.append(5, NewMessage(MessageKind.User, "Write a poem"))
                assertEquals("Write a poem", dao.chat(5)!!.title)
                chats.append(4, NewMessage(MessageKind.User, "Write a list"))
                assertEquals("My notes", dao.chat(4)!!.title)
            } finally {
                db.close()
            }
        }
}
