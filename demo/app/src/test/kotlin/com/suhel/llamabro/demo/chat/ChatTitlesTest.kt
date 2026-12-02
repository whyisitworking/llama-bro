package com.suhel.llamabro.demo.chat

import com.suhel.llamabro.chat.ChatEvent
import com.suhel.llamabro.demo.data.MessageKind
import com.suhel.llamabro.demo.data.MessageState
import com.suhel.llamabro.demo.data.NewMessage
import com.suhel.llamabro.demo.data.settings.LoadConfig
import com.suhel.llamabro.demo.eventually
import com.suhel.llamabro.demo.letAWrongActionLand
import com.suhel.llamabro.demo.runtime.HostState
import com.suhel.llamabro.demo.runtime.use
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.atomic.AtomicInteger

/** Chats titled by the model in the background (D220): when, what ends it, and what always wins over it. */
class ChatTitlesTest : ChatTitlesFixture() {
    /** Each turn's reply waits for its gate in [gates], in order; turns past the last go on at once. */
    private fun gateReplies(vararg gates: CompletableDeferred<Unit>) {
        val turns = AtomicInteger()
        streamer = { convo, text, media, options ->
            flow {
                val gate = gates.getOrNull(turns.getAndIncrement())
                if (gate != null) {
                    emit(ChatEvent.ContentDelta("so far "))
                    gate.await()
                }
                emitAll(sdkStream(convo, text, media, options))
            }
        }
    }

    // ---- when -----------------------------------------------------------------------------------------

    @Test fun theChatHasItsFirstWordsUntilItsTitleComes() =
        runBlocking {
            val reply = gate()
            gateReplies(reply)
            fake.reply { content("Sure.") }
            val chat = newChat()
            chat.send("Plan my week")
            eventually("the reply is being written") { chat.streaming.value != null }
            assertEquals("Plan my week", title(chat.chatId.value))
            letAWrongActionLand()
            assertTrue("nothing is asked while the reply is written", asked.isEmpty())
            reply.complete(Unit)
            val request = askedFor(1)
            assertEquals("the reply is stored first", "done", dao.messagesOf(chat.chatId.value).last().state)
            assertEquals("Plan my week", title(chat.chatId.value))
            request.answer.complete("Title: \"A calm week\"")
            eventually("titled") { title(chat.chatId.value) == "A calm week" }
            chat.close()
        }

    @Test fun aTitleIsNotAReply() =
        runBlocking {
            val chat = answeredChat()
            askedFor(1)
            assertFalse("the bar keeps Send", chat.busy.value)
            assertFalse("nothing says a reply is being written, and Unload is there", engine.replying.value)
            assertNull(chat.limit.value)
            chat.close()
        }

    @Test fun theTitleIsAskedAboutTheFirstExchangeOnceAndNotAgain() =
        runBlocking {
            val chat = answeredChat("Plan my week", "Run on Monday.")
            val request = askedFor(1)
            assertTrue(request.prompt, request.prompt.contains("User: Plan my week\n\nAssistant: Run on Monday."))
            request.answer.complete("A calm week")
            eventually("titled") { title(chat.chatId.value) == "A calm week" }
            fake.reply { content("And Tuesday.") }
            chat.send("And Tuesday?")
            answered(chat, 2)
            letAWrongActionLand()
            assertEquals(1, asked.size)
            chat.close()
        }

    @Test fun everyHeldMessageIsAnsweredBeforeTheTitleIsAsked() =
        runBlocking {
            repeat(2) { fake.reply { content("Reply $it.") } }
            settings.setLastModel(swift.toString())
            val chat = engine.open(0)
            assertTrue(chat.send("one"))
            assertTrue(chat.send("two"))
            val between = CompletableDeferred<Int>()
            dao.beforeInsertMessage = {
                // the second reply's row: the first reply is done and its turn over
                if (dao.messagesOf(chat.chatId.value).count { it.kind == "assistant" } == 1) {
                    letAWrongActionLand()
                    between.complete(asked.size)
                }
            }
            testHub.install(swift)
            models.changed()
            answered(chat, 2)
            assertEquals("no title between the two replies", 0, between.await())
            assertTrue(askedFor(1).prompt.contains("User: one"))
            chat.close()
        }

    @Test fun aStoppedReplyTitlesNothingAndTheNextFinishedOneDoes() =
        runBlocking {
            gateReplies(gate())
            val chat = newChat()
            chat.send("Plan my week")
            eventually("the reply is being written") { chat.streaming.value != null }
            chat.stop()
            eventually("stopped") { !chat.busy.value }
            letAWrongActionLand()
            assertTrue(asked.isEmpty())
            fake.reply { content("Run on Monday.") }
            chat.send("Go on")
            answered(chat, 1)
            assertTrue(askedFor(1).prompt.contains("User: Go on\n\nAssistant: Run on Monday."))
            assertEquals("Plan my week", title(chat.chatId.value))
            chat.close()
        }

    @Test fun aFailedReplyTitlesNothing() =
        runBlocking {
            fake.error(500, "server_error", "no")
            val chat = newChat()
            chat.send("Plan my week")
            eventually("failed") {
                chat.messages.value
                    .lastOrNull()
                    ?.state == MessageState.Failed
            }
            letAWrongActionLand()
            assertTrue(asked.isEmpty())
            chat.close()
        }

    // ---- what ends it ---------------------------------------------------------------------------------

    @Test fun aSendCancelsTheTitleWithoutWaitingForItAndItIsAskedAgain() =
        runBlocking {
            val chat = answeredChat()
            val first = askedFor(1)
            val reply = gate()
            fake.reply { content("And Tuesday.") }
            dao.beforeInsertMessage = { if (dao.messagesOf(chat.chatId.value).size == 3) reply.await() }
            chat.send("And Tuesday?")
            withTimeout(10_000) { first.ended.await() }
            assertTrue("cancelled, not answered", first.cancelled)
            letAWrongActionLand()
            assertEquals("not asked again while the turn runs", 1, asked.size)
            reply.complete(Unit)
            answered(chat, 2)
            val second = askedFor(2)
            assertTrue("still about the first exchange", second.prompt.contains("User: Plan my week"))
            second.answer.complete("A calm week")
            eventually("titled") { title(chat.chatId.value) == "A calm week" }
            chat.close()
        }

    @Test fun anAudioHoldCancelsTheTitleAndItIsAskedAgainAfter() =
        runBlocking {
            val chat = answeredChat()
            val first = askedFor(1)
            val hold = chat.holdModel()!!
            withTimeout(10_000) { first.ended.await() }
            assertTrue(first.cancelled)
            letAWrongActionLand()
            assertEquals(1, asked.size)
            hold.release()
            askedFor(2)
            chat.close()
        }

    @Test fun unloadingCancelsTheTitleAndTheNextReplyAsksAgain() =
        runBlocking {
            val chat = answeredChat()
            val first = askedFor(1)
            assertEquals("the model is let go", true, withTimeoutOrNull(10_000) { engine.releaseModelIfIdle() })
            assertTrue(first.cancelled)
            assertEquals(HostState.Idle, host.state.value)
            letAWrongActionLand()
            assertEquals("it never loads the model", HostState.Idle, host.state.value)
            assertEquals("Plan my week", title(chat.chatId.value))
            fake.reply { content("And Tuesday.") }
            chat.send("And Tuesday?")
            answered(chat, 2)
            askedFor(2)
            chat.close()
        }

    @Test fun anotherModelsLoadCancelsTheTitle() =
        runBlocking {
            val chat = answeredChat()
            val first = askedFor(1)
            withTimeout(10_000) { host.use(deep, LoadConfig()) }
            assertTrue(first.cancelled)
            letAWrongActionLand()
            assertEquals("not asked of a model that didn't write the reply", 1, asked.size)
            chat.close()
        }

    @Test fun aSmallModelIsNotAskedAndALargerOneTitlesTheChatAfterItsReply() =
        runBlocking {
            writesTitles = false
            val chat = answeredChat()
            letAWrongActionLand()
            assertEquals("the small model isn't asked", 0, asked.size)
            assertEquals("Plan my week", title(chat.chatId.value))
            writesTitles = true
            fake.reply { content("And Tuesday.") }
            chat.send("And Tuesday?")
            answered(chat, 2)
            val request = askedFor(1)
            assertTrue("about the first exchange", request.prompt.contains("User: Plan my week"))
            request.answer.complete("A calm week")
            eventually("titled") { title(chat.chatId.value) == "A calm week" }
            chat.close()
        }

    @Test fun aSwitchedModelTitlesTheChatAfterItsOwnReply() =
        runBlocking {
            val chat = answeredChat()
            val first = askedFor(1)
            chat.switchModel(deep)
            eventually("switched") { chat.current.value == deep }
            fake.reply { content("And Tuesday.") }
            chat.send("And Tuesday?")
            answered(chat, 2)
            assertTrue(first.cancelled)
            // the old model may have been asked again between the switch and the send, until its own load ended
            val loaded = host.state.value as HostState.Ready
            assertEquals(deep, loaded.key)
            eventually("the new model is asked") { asked.last().model === loaded.model }
            assertTrue(asked.last().prompt.contains("User: Plan my week"))
            assertTrue("no request of the old model is left", asked.dropLast(1).all { it.cancelled })
            chat.close()
        }

    @Test fun servingCancelsTheTitleAndNoneIsAskedUntilItStops() =
        runBlocking {
            val chat = answeredChat()
            val first = askedFor(1)
            served.value = swift
            withTimeout(10_000) { first.ended.await() }
            assertTrue(first.cancelled)
            letAWrongActionLand()
            assertEquals(1, asked.size)
            served.value = null
            askedFor(2)
            chat.close()
        }

    @Test fun aChatLeftDuringItsTitleIsStillTitled() =
        runBlocking {
            val chat = answeredChat()
            val request = askedFor(1)
            chat.close()
            letAWrongActionLand()
            assertFalse(request.cancelled)
            request.answer.complete("A calm week")
            eventually("titled") { title(chat.chatId.value) == "A calm week" }
        }

    @Test fun theScopeEndingDuringATitleLetsTheModelGo() =
        runBlocking {
            val chat = answeredChat()
            val request = askedFor(1)
            // as AppContainer.close does (F195)
            scope.cancel()
            scope.coroutineContext[Job]!!.join()
            assertTrue(request.cancelled)
            assertEquals(true, withTimeoutOrNull(5_000) { host.release() })
            assertEquals("Plan my week", title(chat.chatId.value))
        }

    // ---- what wins over it ----------------------------------------------------------------------------

    @Test fun aRenameDuringTheTitleStays() =
        runBlocking {
            for (name in listOf("My week", "Plan my week")) {
                val chat = answeredChat()
                val before = asked.size.coerceAtLeast(1)
                val request = askedFor(before)
                val id = chat.chatId.value
                val written = gate()
                // the rename lands between the answer and its write
                dao.beforeWriteTitle = {
                    chats.rename(id, name)
                    written.complete(Unit)
                }
                request.answer.complete("A calm week")
                withTimeout(10_000) { written.await() }
                letAWrongActionLand()
                assertEquals(name, title(id))
                chat.close()
                dao.beforeWriteTitle = {}
                asked.clear()
            }
        }

    @Test fun aRenamedChatIsNotAskedAbout() =
        runBlocking {
            val reply = gate()
            gateReplies(reply)
            fake.reply { content("Sure.") }
            val chat = newChat()
            chat.send("Plan my week")
            eventually("the reply is being written") { chat.streaming.value != null }
            chats.rename(chat.chatId.value, "My week")
            reply.complete(Unit)
            answered(chat, 1)
            letAWrongActionLand()
            assertTrue(asked.isEmpty())
            chat.close()
        }

    @Test fun deletingTheChatEndsItsTitleFirst() =
        runBlocking {
            val chat = answeredChat()
            val request = askedFor(1)
            withTimeout(10_000) { engine.delete(chat.chatId.value).join() }
            assertTrue("ended before the chat went", request.cancelled)
            assertNull(dao.chat(chat.chatId.value))
            letAWrongActionLand()
            assertEquals("and not asked again", 1, asked.size)
            chat.close()
        }

    @Test fun deletingAnotherChatDoesntWaitForTheTitle() =
        runBlocking {
            val other = answeredChat("The other chat")
            askedFor(1).answer.complete("Another chat")
            eventually("titled") { title(other.chatId.value) == "Another chat" }
            val chat = answeredChat()
            val request = askedFor(2)
            withTimeout(10_000) { engine.delete(other.chatId.value).join() }
            assertFalse("this one's title goes on", request.ended.isCompleted)
            other.close()
            chat.close()
        }

    @Test fun aRewriteEndsTheTitleBeforeItCutsAndTheNewExchangeIsAskedAbout() =
        runBlocking {
            val chat = answeredChat("Plan my week", "Run on Monday.")
            val first = askedFor(1)
            var endedBeforeTheCut: Boolean? = null
            dao.beforeDeleteFrom = { endedBeforeTheCut = first.ended.isCompleted }
            fake.reply { content("Rest all month.") }
            chat.edit(0, "Plan my month")
            val second = askedFor(2)
            assertEquals(true, endedBeforeTheCut)
            assertTrue(first.cancelled)
            assertTrue(second.prompt, second.prompt.contains("User: Plan my month\n\nAssistant: Rest all month."))
            assertEquals("the words follow the edit", "Plan my month", title(chat.chatId.value))

            dao.beforeDeleteFrom = { endedBeforeTheCut = second.ended.isCompleted }
            fake.reply { content("Walk all month.") }
            chat.regenerate(1)
            assertTrue(askedFor(3).prompt.contains("Assistant: Walk all month."))
            assertEquals(true, endedBeforeTheCut)
            chat.close()
        }

    @Test fun theChatWhoseReplyFinishedLastIsTitled() =
        runBlocking {
            val a = answeredChat("The first chat")
            val first = askedFor(1)
            val b = answeredChat("The second chat")
            val second = askedFor(2)
            assertTrue(first.cancelled)
            assertTrue(second.prompt.contains("User: The second chat"))
            second.answer.complete("A second chat")
            eventually("titled") { title(b.chatId.value) == "A second chat" }
            letAWrongActionLand()
            assertEquals("The first chat", title(a.chatId.value))
            assertEquals(2, asked.size)
            a.close()
            b.close()
        }

    // ---- what can't be a title ------------------------------------------------------------------------

    @Test fun anAnswerThatIsNoTitleKeepsTheWordsAndIsNotAskedAgain() =
        runBlocking {
            for (answer in listOf(null, "", "Hi", "x".repeat(100))) {
                asked.clear()
                val chat = answeredChat()
                askedFor(1).answer.complete(answer)
                eventually("settled") { dao.chat(chat.chatId.value)?.titleOpen == false }
                assertEquals("Plan my week", title(chat.chatId.value))
                fake.reply { content("And Tuesday.") }
                chat.send("And Tuesday?")
                answered(chat, 2)
                letAWrongActionLand()
                assertEquals(1, asked.size)
                chat.close()
            }
        }

    @Test fun aTitleThatFailsKeepsTheWordsSilentlyAndTheNextChatIsTitled() =
        runBlocking {
            val chat = answeredChat()
            askedFor(1).answer.completeExceptionally(IllegalStateException("the model failed"))
            eventually("settled") { dao.chat(chat.chatId.value)?.titleOpen == false }
            assertEquals("Plan my week", title(chat.chatId.value))
            assertNull("nothing is said", chat.limit.value)
            chat.close()
            val next = answeredChat("Another chat")
            askedFor(2).answer.complete("A second chat")
            eventually("the next chat is titled") { title(next.chatId.value) == "A second chat" }
            next.close()
        }

    @Test fun aTitleTheDatabaseRefusesLeavesTheNextOnesWorking() =
        runBlocking {
            val chat = answeredChat()
            dao.beforeWriteTitle = { error("disk full") }
            askedFor(1).answer.complete("A calm week")
            eventually("ended") { asked[0].ended.isCompleted }
            letAWrongActionLand()
            dao.beforeWriteTitle = {}
            assertEquals("Plan my week", title(chat.chatId.value))
            fake.reply { content("And Tuesday.") }
            chat.send("And Tuesday?")
            answered(chat, 2)
            askedFor(2).answer.complete("A calm week")
            eventually("titled") { title(chat.chatId.value) == "A calm week" }
            chat.close()
        }

    @Test fun aChatReopenedAfterProcessDeathIsTitledByItsNextReply() =
        runBlocking {
            install()
            // what a process that died during the title left: the words, still open, and nothing under way
            val id = chats.createChat("$swift", userMessage("Plan my week")).chatId
            chats.append(id, reply("Run on Monday."))
            host.use(swift, LoadConfig())
            val chat = engine.open(id)
            eventually("open") { chat.messages.value.size == 2 }
            letAWrongActionLand()
            assertTrue("nothing runs on opening", asked.isEmpty())
            fake.reply { content("And Tuesday.") }
            chat.send("And Tuesday?")
            eventually("answered") { chat.messages.value.size == 4 }
            assertTrue(askedFor(1).prompt.contains("User: Plan my week\n\nAssistant: Run on Monday."))
            chat.close()
        }

    private fun userMessage(text: String) = NewMessage(MessageKind.User, text)

    private fun reply(text: String) = NewMessage(MessageKind.Assistant, text, modelKey = "$swift")
}
