package com.suhel.llamabro.demo.data

import com.suhel.llamabro.demo.chat.FakeChatDao
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/**
 * The files of the rows an edit, a regenerate or a deletion removes are the ones those rows held when they went: read
 * in the same transaction, so a row written just before it (here, by the fake's hook) loses no file to the sweep.
 */
class ChatRowFilesTest {
    @get:Rule val folder = TemporaryFolder()
    private val dao = FakeChatDao()
    private val images by lazy { File(folder.root, "images").apply { mkdirs() } }
    private val chats by lazy { ChatRepository(dao, ImageStore(images), { 1_000L }) }

    private fun picture(name: String) = name.also { File(images, it).writeText("jpeg") }

    private fun left() =
        images
            .listFiles()!!
            .filter { it.isFile }
            .map { it.name }
            .sorted()

    private suspend fun aChatWithAPicture(): Long {
        val chatId =
            chats.createChat("r/m:Q4", NewMessage(MessageKind.User, "what is this?", listOf(picture("a.jpg")))).chatId
        chats.append(chatId, NewMessage(MessageKind.Assistant, "a fern"))
        // a row written as the transaction begins: its picture is one the removed rows hold
        dao.beforeTransaction = {
            dao.beforeTransaction = {}
            chats.append(chatId, NewMessage(MessageKind.User, "and this?", listOf(picture("late.jpg"))))
        }
        return chatId
    }

    @Test fun anEditTakesTheFilesOfEveryRowItRemoves() =
        runBlocking {
            val chatId = aChatWithAPicture()
            chats.rewriteFrom(chatId, position = 0)
            assertEquals(emptyList<String>(), left())
        }

    @Test fun aDeletedChatTakesTheFilesOfEveryRow() =
        runBlocking {
            val chatId = aChatWithAPicture()
            chats.delete(chatId)
            assertEquals(emptyList<String>(), left())
        }
}
