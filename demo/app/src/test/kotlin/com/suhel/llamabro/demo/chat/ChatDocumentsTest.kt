package com.suhel.llamabro.demo.chat

import com.suhel.llamabro.demo.data.DocumentStore
import com.suhel.llamabro.demo.data.MessageKind
import com.suhel.llamabro.demo.data.MessageState
import com.suhel.llamabro.demo.data.NewMessage
import com.suhel.llamabro.demo.eventually
import com.suhel.llamabro.demo.letAWrongActionLand
import com.suhel.llamabro.demo.models.Catalog
import com.suhel.llamabro.demo.runtime.DocumentLimits
import com.suhel.llamabro.demo.runtime.LimitAction
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** A chat with attached documents: whole or searched, decided once, and never answered without them. */
class ChatDocumentsTest : ChatDocumentsFixture() {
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

    @Test fun aLongDocumentNothingCanSearchIsNotTakenAndTheDraftKeepsIt() =
        runBlocking {
            val chat = loadedChat()
            indexes.embedderHere = false
            val size =
                com.suhel.llamabro.demo.models.Format
                    .sizeText(Catalog.embedder.modelBytes)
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

    @Test fun aQuestionWhoseReplyFailedIsSentJoinedToTheNextAsItIsCounted() =
        runBlocking {
            val chat = newChat()
            fake.error(500, "server_error", "it broke")
            assertTrue(chat.send("first"))
            eventually("the reply failed") { rows(chat).any { it.state == MessageState.Failed } }
            eventually("the turn ended") { !engine.replying.value }
            counts(document = 10, prompt = 100)
            fake.reply { content("Yes.") }
            assertTrue(chat.send("second", document = draft()))
            answered(chat, 1)
            // some templates refuse two user turns in a row (F27)
            assertEquals(listOf("first\n\nsecond\n\n--- PDF File: Lease.pdf ---\nPets are allowed."), asked(1))
            assertEquals("the turn is sent what was counted", counted().map { it.second }, asked(1))
            chat.close()
        }

    @Test fun aTypedMessageAfterVoiceModeHasWhatWasSaidThere() =
        runBlocking {
            val chat = newChat()
            fake.reply { content("Hello.") }
            assertTrue(chat.send("hi"))
            answered(chat, 1)
            val voice = checkNotNull(chat.voiceChat())
            voice.append(NewMessage(MessageKind.User, "a spoken question", emptyList()))
            voice.append(NewMessage(MessageKind.Assistant, "a spoken reply", emptyList()))
            fake.reply { content("Yes.") }
            assertTrue(chat.send("and now?"))
            answered(chat, 3)
            assertEquals(listOf("hi", "Hello.", "a spoken question", "a spoken reply", "and now?"), asked(1))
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
}
