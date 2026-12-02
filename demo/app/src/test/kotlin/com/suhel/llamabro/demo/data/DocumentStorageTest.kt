package com.suhel.llamabro.demo.data

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.suhel.llamabro.demo.data.db.ChatDatabase
import com.suhel.llamabro.demo.data.db.MessageDocument
import com.suhel.llamabro.demo.letAWrongActionLand
import com.suhel.llamabro.demo.tearDown
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.File

/** An attached document's private copies, its text and its index, in SQLite and real files: they go with its row. */
@RunWith(RobolectricTestRunner::class)
class DocumentStorageTest {
    @get:Rule val folder = TemporaryFolder()
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val db = Room.inMemoryDatabaseBuilder(context, ChatDatabase::class.java).build()
    private val dir by lazy { File(folder.root, "documents") }
    private val store by lazy { DocumentStore(dir) }
    private val chats by lazy {
        ChatRepository(db.chatDao(), ImageStore(File(folder.root, "images")), { 1_000 }, documentStore = store)
    }

    @After fun close() = tearDown("the database's close", wait = { db.close() })

    /** A sent document with its index. */
    private suspend fun sent(name: String): MessageDocument {
        val file = store.save("the text of $name")
        assertTrue(store.commit(file))
        File(store.index(file), "vectors.bin").apply { parentFile!!.mkdirs() }.writeText("1")
        return MessageDocument(file, name, pages = 12)
    }

    private fun question(document: MessageDocument?, text: String = "") =
        NewMessage(MessageKind.User, text, document = document)

    private fun assertKept(document: MessageDocument) {
        assertTrue("its text", store.file(document.file).exists())
        assertTrue("its index", store.index(document.file).exists())
    }

    private fun assertGone(document: MessageDocument) {
        assertFalse("its text", store.file(document.file).exists())
        assertFalse("its index", store.index(document.file).exists())
    }

    @Test fun aDeletionWaitsForAUseOfItsIndexToEnd() =
        runBlocking {
            val lease = sent("Lease agreement.pdf")
            val searching = CompletableDeferred<Unit>()
            val done = CompletableDeferred<Unit>()
            val search =
                launch(Dispatchers.IO) {
                    store.holdingIndex(lease.file) {
                        searching.complete(Unit)
                        done.await()
                        // the index the use writes as it ends: a deletion under it would leave this behind
                        File(store.index(lease.file), "chunks.jsonl").writeText("2")
                    }
                }
            searching.await()
            val deleting = launch(Dispatchers.IO) { store.delete(listOf(lease.file)) }
            letAWrongActionLand()
            assertTrue("it waits for the use", deleting.isActive)
            done.complete(Unit)
            search.join()
            deleting.join()
            assertGone(lease)
        }

    @Test fun aDocumentIsStoredWithItsMessageAndWhatWasDecidedStays() =
        runBlocking {
            val lease = sent("Lease agreement.pdf")
            val made = chats.createChat("r/m:Q4", question(lease))
            assertEquals(
                "Lease agreement.pdf",
                chats
                    .chats()
                    .first()
                    .single()
                    .title,
            )
            chats.append(made.chatId, question(null, "And pets?"))
            chats.update(made.messageId, MessageChange(documentWhole = true))
            chats.update(made.messageId, MessageChange(state = MessageState.Done))
            val rows = chats.messages(made.chatId).first()
            assertEquals(lease.copy(whole = true), rows[0].document)
            assertNull(rows[1].document)
        }

    @Test fun anEditKeepsItsDocumentAndDeletesThoseAfterIt() =
        runBlocking {
            val before = sent("a.pdf")
            val edited = sent("b.pdf")
            val after = sent("c.pdf")
            val id = chats.createChat("r/m:Q4", question(before)).chatId
            chats.append(id, question(edited, "old"))
            chats.append(id, question(after))
            chats.rewriteFrom(id, 1, listOf(question(edited, "new")))
            assertKept(before)
            assertKept(edited)
            assertGone(after)
        }

    @Test fun aRegenerateKeepsItsQuestionsDocument() =
        runBlocking {
            val lease = sent("a.pdf")
            val made = chats.createChat("r/m:Q4", question(lease))
            chats.append(made.chatId, NewMessage(MessageKind.Assistant, "reply"))
            chats.rewriteFrom(made.chatId, 1, askAgain = made.messageId)
            assertKept(lease)
            assertEquals(
                lease,
                chats
                    .messages(made.chatId)
                    .first()
                    .single()
                    .document,
            )
        }

    @Test fun deletingAChatDeletesItsDocumentsAndNoOtherChats() =
        runBlocking {
            val mine = sent("a.pdf")
            val others = sent("b.pdf")
            val id = chats.createChat("r/m:Q4", question(mine)).chatId
            chats.createChat("r/m:Q4", question(others))
            chats.delete(id)
            assertGone(mine)
            assertKept(others)
        }

    @Test fun theNextStartClearsWhatACrashLeftAtOnceAndNothingElse() =
        runBlocking {
            val stored = sent("a.pdf")
            val left = sent("b.pdf")
            val drafted = store.save("a draft")
            chats.createChat("r/m:Q4", question(stored))
            chats.sweepOrphans()
            assertKept(left) // sent in this process: its row may still be on its way
            val restarted = DocumentStore(dir)
            val nextStart =
                ChatRepository(db.chatDao(), ImageStore(File(folder.root, "images")), { 1_000 }, null, restarted)
            nextStart.sweepOrphans()
            assertGone(left)
            assertKept(stored)
            assertTrue("a draft is the screen's, not a message's", restarted.draftFile(drafted).exists())
        }

    @Test fun aDocumentGoneFromTheDraftIsNotSentAndOneNotStoredComesBack() =
        runBlocking {
            assertFalse(store.commit("gone.txt"))
            val file = store.save("text")
            assertTrue(store.commit(file))
            store.uncommit(file)
            assertEquals("text", store.draftFile(file).readText())
            assertFalse(store.file(file).exists())
        }

    @Test fun aDocumentSentAsTheStartsSweepListsTheFolderIsKept() =
        runBlocking {
            lateinit var sweeping: DocumentStore
            var name: String? = null
            val watched =
                object : File(dir.path) {
                    override fun listFiles(): Array<File>? {
                        // it is sent at the last moment it can still be listed
                        name?.let { runBlocking { assertTrue(sweeping.commit(it)) } }
                        name = null
                        return super.listFiles()
                    }
                }
            sweeping = DocumentStore(watched)
            val sent = sweeping.save("text")
            name = sent
            sweeping.deleteUnreferenced(emptySet())
            assertTrue("its row is about to name it", sweeping.file(sent).exists())
        }
}
