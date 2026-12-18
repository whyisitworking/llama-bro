package com.suhel.llamabro.demo.data

import androidx.room.Room
import androidx.room.testing.MigrationTestHelper
import androidx.test.platform.app.InstrumentationRegistry
import com.suhel.llamabro.demo.data.db.ChatDatabase
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test

/** A phone that kept chats in version 1 opens them in version 2 with every message as it was (the reply stats). */
class ChatDatabaseMigrationTest {
    private val name = "migration-test.db"

    @get:Rule val helper = MigrationTestHelper(InstrumentationRegistry.getInstrumentation(), ChatDatabase::class.java)

    @Test fun version1ChatsOpenInVersion2() {
        helper.createDatabase(name, 1).apply {
            execSQL("INSERT INTO chats (id, title, createdAt, updatedAt, modelKey) VALUES (1, 'Hi', 1, 2, 'r/m:Q4')")
            execSQL(
                "INSERT INTO messages (chatId, position, kind, text, images, sentAt, wordsPerSecond, state) " +
                    "VALUES (1, 0, 'assistant', 'Hello!', '', 2, 12.5, 'done')",
            )
            close()
        }
        helper.runMigrationsAndValidate(name, 2, true).close()

        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val db = Room.databaseBuilder(context, ChatDatabase::class.java, name).build()
        try {
            val message =
                runBlocking {
                    db
                        .chatDao()
                        .messages(1)
                        .first()
                        .single()
                }
            assertEquals("Hello!", message.text)
            assertEquals(12.5, message.wordsPerSecond!!, 0.0)
            assertNull("a reply from version 1 has no stats", message.stats)
        } finally {
            db.close()
            context.deleteDatabase(name)
        }
    }

    /** The Hub cache arrives in version 5 as empty tables; chats and messages are untouched. */
    @Test fun version4ChatsOpenInVersion5WithEmptyHubTables() {
        helper.createDatabase(name, 4).apply {
            execSQL("INSERT INTO chats (id, title, createdAt, updatedAt, modelKey) VALUES (1, 'Hi', 1, 2, 'r/m:Q4')")
            execSQL(
                "INSERT INTO messages (chatId, position, kind, text, images, sentAt, state) " +
                    "VALUES (1, 0, 'user', 'Hello!', '', 2, 'done')",
            )
            close()
        }
        helper.runMigrationsAndValidate(name, 5, true).close()

        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val db = Room.databaseBuilder(context, ChatDatabase::class.java, name).build()
        try {
            runBlocking {
                assertEquals(
                    "Hello!",
                    db
                        .chatDao()
                        .messages(1)
                        .first()
                        .single()
                        .text,
                )
                assertEquals(emptyList<Any>(), db.hubCacheDao().records().first())
                assertEquals(emptyList<Any>(), db.hubCacheDao().recentSearches(8).first())
                db.query("SELECT * FROM hub_result WHERE search = 'qwen'", null).use { assertEquals(0, it.count) }
            }
        } finally {
            db.close()
            context.deleteDatabase(name)
        }
    }

    /**
     * Version 6 adds a download record's model-file bytes: the phone's version-5 chats and a download under way keep
     * everything, and the record reads 0 for the bytes it never stored (the row then falls back to its total).
     */
    @Test fun version5ChatsAndRecordsOpenInVersion6() {
        helper.createDatabase(name, 5).apply {
            execSQL("INSERT INTO chats (id, title, createdAt, updatedAt, modelKey) VALUES (1, 'Hi', 1, 2, 'r/m:Q4')")
            execSQL(
                "INSERT INTO messages (chatId, position, kind, text, images, sentAt, state) " +
                    "VALUES (1, 0, 'user', 'Hello!', '', 2, 'done')",
            )
            execSQL(
                "INSERT INTO download_record (model, name, maker, totalBytes, startedAt) " +
                    "VALUES ('r/m:Q4_K_M', 'M', 'Google', 3400000000, 7)",
            )
            close()
        }
        helper.runMigrationsAndValidate(name, 6, true).close()

        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val db = Room.databaseBuilder(context, ChatDatabase::class.java, name).build()
        try {
            runBlocking {
                assertEquals(
                    "Hello!",
                    db
                        .chatDao()
                        .messages(1)
                        .first()
                        .single()
                        .text,
                )
                val record = db.hubCacheDao().record("r/m:Q4_K_M").first()!!
                assertEquals(3_400_000_000L, record.totalBytes)
                assertEquals("Google", record.maker)
                assertEquals(0L, record.modelBytes)
            }
        } finally {
            db.close()
            context.deleteDatabase(name)
        }
    }

    /**
     * Version 7 replaces the one-page search answers with search pages and their cursors (D127): the phone's version-6
     * chats and records keep everything, the new tables are there and empty, and the old answers are gone.
     */
    @Test fun version6ChatsAndRecordsOpenInVersion7WithSearchPages() {
        helper.createDatabase(name, 6).apply {
            execSQL("INSERT INTO chats (id, title, createdAt, updatedAt, modelKey) VALUES (1, 'Hi', 1, 2, 'r/m:Q4')")
            execSQL(
                "INSERT INTO messages (chatId, position, kind, text, images, sentAt, state) " +
                    "VALUES (1, 0, 'user', 'Hello!', '', 2, 'done')",
            )
            execSQL(
                "INSERT INTO download_record (model, name, maker, totalBytes, modelBytes, startedAt) " +
                    "VALUES ('r/m:Q4_K_M', 'M', 'Google', 3400000000, 3000000000, 7)",
            )
            execSQL("INSERT INTO hub_search (`query`, rowsJson, fetchedAt) VALUES ('qwen', '[]', 3)")
            close()
        }
        helper.runMigrationsAndValidate(name, 7, true).apply {
            query("SELECT name FROM sqlite_master WHERE type = 'table' AND name = 'hub_search'").use {
                assertEquals("the one-page answers are dropped", 0, it.count)
            }
            for (table in listOf("hub_result", "hub_search_page")) {
                query("SELECT COUNT(*) FROM $table").use {
                    it.moveToFirst()
                    assertEquals("$table is there and empty", 0, it.getInt(0))
                }
            }
            close()
        }

        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val db = Room.databaseBuilder(context, ChatDatabase::class.java, name).build()
        try {
            runBlocking {
                assertEquals(
                    "Hello!",
                    db
                        .chatDao()
                        .messages(1)
                        .first()
                        .single()
                        .text,
                )
                val record = db.hubCacheDao().record("r/m:Q4_K_M").first()!!
                assertEquals(3_000_000_000L, record.modelBytes)
                db.query("SELECT * FROM hub_result WHERE search = 'qwen'", null).use { assertEquals(0, it.count) }
                assertNull(db.hubCacheDao().searchPage("qwen"))
            }
        } finally {
            db.close()
            context.deleteDatabase(name)
        }
    }

    /**
     * Version 8 adds a chat's "Use my library" and a reply's sources (docs/design/rag.md): the phone's version-7 chats
     * keep every message, start with the library off, and their replies have no sources.
     */
    @Test fun version7ChatsOpenInVersion8WithTheLibraryOffAndNoSources() {
        helper.createDatabase(name, 7).apply {
            execSQL("INSERT INTO chats (id, title, createdAt, updatedAt, modelKey) VALUES (1, 'Hi', 1, 2, 'r/m:Q4')")
            execSQL(
                "INSERT INTO messages (chatId, position, kind, text, images, sentAt, state) " +
                    "VALUES (1, 0, 'assistant', 'Hello!', '', 2, 'done')",
            )
            close()
        }
        helper.runMigrationsAndValidate(name, 8, true).close()

        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val db = Room.databaseBuilder(context, ChatDatabase::class.java, name).build()
        try {
            runBlocking {
                val dao = db.chatDao()
                val message = dao.messages(1).first().single()
                assertEquals("Hello!", message.text)
                assertNull("a reply from version 7 has no sources", message.sources)
                assertNull("nor passages", message.passages)
                assertEquals(false, dao.useLibrary(1).first())
                assertEquals(false, dao.chat(1)!!.useLibrary)
            }
        } finally {
            db.close()
            context.deleteDatabase(name)
        }
    }

    /**
     * Version 9 says whether the model may still title a chat (D220), and clears out the chats nobody wrote in: only
     * those still called "New chat" with no sampling of their own. Every other chat keeps its rows and its title.
     */
    @Test fun version8ChatsOpenInVersion9WithoutTheUntouchedEmptyOnes() {
        helper.createDatabase(name, 8).apply {
            val chat = "INSERT INTO chats (id, title, createdAt, updatedAt, modelKey, sampling) VALUES "
            execSQL("$chat (1, 'New chat', 1, 2, 'r/m:Q4', NULL)")
            execSQL("$chat (2, 'New chat', 1, 2, 'r/m:Q4', NULL)")
            execSQL("$chat (3, 'My notes', 1, 2, 'r/m:Q4', NULL)")
            execSQL("$chat (4, 'New chat', 1, 2, 'r/m:Q4', 'temperature=0.2')")
            execSQL("$chat (5, 'Hi', 1, 2, 'r/m:Q4', NULL)")
            val message = "INSERT INTO messages (chatId, position, kind, text, images, sentAt, state) VALUES "
            execSQL("$message (2, 0, 'switch', 'Switched to Qwen3.5 4B', '', 2, 'done')")
            execSQL("$message (5, 0, 'user', 'Hi', '', 2, 'done')")
            close()
        }
        helper.runMigrationsAndValidate(name, 9, true).close()

        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val db = Room.databaseBuilder(context, ChatDatabase::class.java, name).build()
        try {
            runBlocking {
                val dao = db.chatDao()
                val titles = dao.summaries("").first().associate { it.id to it.title }
                assertEquals(mapOf(3L to "My notes", 4L to "New chat", 5L to "Hi"), titles)
                assertEquals("its divider went with it", 0, dao.messagesOf(2).size)
                assertEquals("Hi", dao.messagesOf(5).single().text)
                assertNull("no document", dao.messagesOf(5).single().document)
                val open = listOf(3L, 4L, 5L).filter { dao.chat(it)!!.titleOpen }
                assertEquals("only the kept empty New chat can still be named", listOf(4L), open)
            }
        } finally {
            db.close()
            context.deleteDatabase(name)
        }
    }
}
