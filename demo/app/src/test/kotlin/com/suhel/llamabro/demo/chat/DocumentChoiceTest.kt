package com.suhel.llamabro.demo.chat

import com.suhel.llamabro.LlamaBroException
import com.suhel.llamabro.demo.data.MessageState
import com.suhel.llamabro.demo.data.NewVoice
import com.suhel.llamabro.demo.eventually
import com.suhel.llamabro.demo.models.Catalog
import com.suhel.llamabro.demo.runtime.DocumentLimits
import com.suhel.llamabro.demo.runtime.Limits
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** Whether a document goes whole, decided by a count of the very prompt that is sent. */
class DocumentChoiceTest : ChatDocumentsFixture() {
    private fun textIs(tokens: Int) = fake.raw(200, """{"tokens":${List(tokens) { 1 }}}""")

    private fun prompt(body: String): JsonObject =
        JsonObject(Json.parseToJsonElement(body).jsonObject - setOf("stream", "stream_options", "return_progress"))

    private fun assertSentIsCounted(chatRequest: Int = fake.chatRequests.lastIndex) =
        assertEquals(prompt(fake.chatRequests[chatRequest]), prompt(fake.countRequests.last()))

    private fun picture(name: String = "a.jpg") =
        name.also {
            File(folder.root, "images/draft").mkdirs()
            File(folder.root, "images/draft/$it").writeBytes(byteArrayOf(1, 2, 3))
        }

    private fun recording(name: String = "a.wav") =
        name.also {
            File(folder.root, "audio").mkdirs()
            File(folder.root, "audio/$it").writeBytes("RIFF....WAVEfmt ".toByteArray())
        }

    private suspend fun usingTheLibrary(chat: ChatEngine.ChatHandle) {
        eventually("the toggle is offered") { chat.useLibrary.value == false }
        chat.setUseLibrary(true).join()
    }

    @Test fun aDraftsPicturesAndRecordingAreCountedFromTheirFiles() =
        runBlocking {
            fake.supportsVision = true
            fake.supportsAudio = true
            val chat = loadedChat()
            textIs(10)
            fake.tokenCount(6_145) // past what leaves room for the reply: only a real count says so
            indexes.embedderHere = false
            val voice = NewVoice(recording(), 1_000, emptyList())
            assertFalse(chat.send("", listOf(picture()), voice, draft()))
            assertEquals(DocumentLimits.needsEmbedder(), chat.limit.value)
            val counted = fake.countRequests.single()
            assertTrue(counted, "image_url" in counted && "input_audio" in counted)
            chat.close()
        }

    /** llama.cpp's answer for a picture or recording it can't decode. */
    private fun cantDecode() =
        fake.raw(500, """{"error":{"code":500,"message":"Failed to load image or audio file","type":"server_error"}}""")

    @Test fun aPictureThatCantBeReadIsSaidToBeAndTheDraftStays() =
        runBlocking {
            fake.supportsVision = true
            // the count and then the picture on its own; a missing one fails its count before it is asked
            for ((name, answers) in listOf(picture() to 2, "gone.jpg" to 1)) {
                val chat = loadedChat()
                textIs(10)
                repeat(answers) { cantDecode() }
                val document = draft()
                assertFalse(name, chat.send("What is it?", listOf(name), document = document))
                assertEquals(name, DocumentLimits.unreadableMedia(), chat.limit.value)
                assertEquals(name, RetryTarget.Draft, chat.retryTarget())
                assertTrue(name, store.draftFile(document.file).exists())
                assertEquals("nothing is stored", 0L, chat.chatId.value)
                chat.close()
            }
        }

    @Test fun aFailureThatIsntThePicturesIsntBlamedOnIt() =
        runBlocking {
            fake.supportsVision = true
            val chat = loadedChat()
            textIs(10)
            val refused = """{"error":{"code":400,"message":"the template refused","type":"invalid_request_error"}}"""
            fake.raw(400, refused)
            fake.tokenCount(5) // the picture on its own is fine
            assertFalse(chat.send("What is it?", listOf(picture()), document = draft()))
            assertEquals(DocumentLimits.notSearched(), chat.limit.value)
            chat.close()
        }

    @Test fun aCountThatFailsWithNothingWrongInTheMediaBlamesNoPicture() =
        runBlocking {
            val chat = newChat()
            textIs(10)
            // no count is scripted, so it fails
            assertTrue(chat.send("What is it?", document = draft()))
            eventually("the line") { chat.limit.value == DocumentLimits.notSearched() }
            assertEquals(listOf(MessageState.Held), rows(chat).map { it.state })
            assertEquals("not decided", null, rows(chat).single().document?.whole)
            chat.close()
        }

    @Test fun decidingADraftDoesntUseUpTheNoteOfItsModelsLoad() =
        runBlocking {
            fake.failLoad(LlamaBroException.ModelLoadFailed.Reason.InsufficientMemory, "not enough memory", times = 1)
            val chat = loadedChat() // the second load is the one that works, and has the note
            textIs(10)
            fake.tokenCount(100)
            fake.reply { content("Yes.") }
            assertTrue(chat.send("Can I have a cat?", document = draft()))
            answered(chat, 1)
            assertEquals(Limits.memoryWarning("Qwen3.5 0.8B"), chat.limit.value)
            chat.close()
        }

    @Test fun theLibrarysToolIsCounted() =
        runBlocking {
            val chat = loadedChat()
            usingTheLibrary(chat)
            textIs(10)
            fake.tokenCount(100)
            fake.reply { content("Yes.") }
            assertTrue(chat.send("Can I have a cat?", document = draft()))
            answered(chat, 1)
            assertEquals("decided before it was stored, so counted once", 1, fake.countRequests.size)
            assertTrue("\"tools\"" in fake.countRequests.single())
            assertEquals(true, rows(chat).first().document?.whole)
            chat.close()
        }

    @Test fun theLibrarysPassagesAreCountedInTheTurn() =
        runBlocking {
            usesTools = false
            val chat = loadedChat()
            usingTheLibrary(chat)
            textIs(10) // for the draft, which can't be decided before the search
            textIs(10)
            fake.tokenCount(100)
            fake.reply { content("Yes [1].") }
            assertTrue(chat.send("Can I have a cat?", document = draft()))
            answered(chat, 1)
            assertTrue("Pets need a deposit." in fake.countRequests.single())
            assertSentIsCounted()
            assertEquals(true, rows(chat).first().document?.whole)
            chat.close()
        }

    @Test fun aWholeDocumentWithTooMuchBesideItIsSearchedInTheTurnAndKeepsNothingOfTheTry() =
        runBlocking {
            usesTools = false
            val chat = loadedChat()
            usingTheLibrary(chat)
            textIs(10)
            textIs(10)
            fake.tokenCount(6_145)
            fake.reply { content("Yes [1].") }
            assertTrue(chat.send("Can I have a cat?", document = draft()))
            answered(chat, 1)
            assertEquals(false, rows(chat).first().document?.whole)
            assertTrue("its text isn't sent", "---" !in asked(0).single())
            assertEquals(listOf(1, 2), rows(chat).last().sources.map { it.number })
            chat.close()
        }

    @Test fun beforeASearchedDocumentsPassagesAreKnownANewOneWaitsForTheTurn() =
        runBlocking {
            val chat = loadedChat()
            textIs(5_000)
            fake.reply { content("Yes [1].") }
            assertTrue(chat.send("Can I have a cat?", document = draft()))
            answered(chat, 1)
            textIs(10)
            textIs(10)
            fake.tokenCount(100)
            fake.reply { content("Yes.") }
            assertTrue(chat.send("And this?", document = draft(text = "No dogs.", name = "Rules.txt", pages = null)))
            answered(chat, 2)
            assertEquals("counted once, in the turn", 1, fake.countRequests.size)
            assertSentIsCounted()
            assertEquals(listOf(false, true), rows(chat).mapNotNull { it.document?.whole })
            chat.close()
        }

    @Test fun aSearchedDocumentWhoseEmbedderWasRemovedOffersItAndIsAnsweredOnceItArrives() =
        runBlocking {
            val chat = newChat()
            textIs(5_000)
            fake.reply { content("Yes [1].") }
            assertTrue(chat.send("Can I have a cat?", document = draft()))
            answered(chat, 1)
            indexes.embedderHere = false
            assertTrue(chat.send("And a dog?"))
            eventually("the line offers it") { chat.limit.value == DocumentLimits.needsEmbedder() }
            assertEquals(MessageState.Held, rows(chat).last().state)
            fake.reply { content("Still yes [1].") }
            indexes.embedderHere = true
            testHub.install(Catalog.embedder.key)
            models.changed()
            answered(chat, 2)
            chat.close()
        }
}
