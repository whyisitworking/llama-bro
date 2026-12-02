package com.suhel.llamabro.demo.chat

import com.suhel.llamabro.chat.ChatEvent
import com.suhel.llamabro.demo.data.MessageKind
import com.suhel.llamabro.demo.data.MessageState
import com.suhel.llamabro.demo.data.NewMessage
import com.suhel.llamabro.demo.eventually
import com.suhel.llamabro.demo.letAWrongActionLand
import com.suhel.llamabro.demo.models.installedModel
import com.suhel.llamabro.demo.runtime.HostState
import com.suhel.llamabro.hub.HfModel
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** A chat exists only once its first message is stored, and with it (D220). */
class ChatEngineCreationTest : ChatTitlesFixture() {
    private fun staged(name: String): String {
        images.draftFile(name).apply { parentFile!!.mkdirs() }.writeBytes(byteArrayOf(1))
        return name
    }

    private suspend fun noChat(chat: ChatEngine.ChatHandle) {
        assertEquals(0L, chat.chatId.value)
        assertEquals(emptyList<String>(), titles())
    }

    @Test fun choosingAModelCreatesNoChatAndTheFirstMessageUsesIt() =
        runBlocking {
            val chat = newChat()
            settings.pinDefault(swift.toString())
            chat.switchModel(deep)
            eventually("remembered") { settings.settings.first().lastModel == deep.toString() }
            noChat(chat)
            assertEquals(NewChatChoices(deep), chat.newChatChoices.first())
            fake.reply { content("Hi.") }
            assertTrue(chat.send("Hello"))
            answered(chat, 1)
            assertEquals(deep.toString(), chats.modelKey(chat.chatId.value))
            assertTrue("no divider", chat.messages.value.none { it.kind == MessageKind.Switch })
            chat.close()
        }

    @Test fun whatWasChosenSurvivesOverThePinnedDefault() =
        runBlocking {
            install()
            settings.pinDefault(swift.toString())
            // a restored screen hands back what the last process saved
            val chat = engine.open(0, NewChatChoices(deep, useLibrary = true))
            eventually("the chosen model") { chat.current.value == deep }
            noChat(chat)
            assertTrue(chat.send("Hello"))
            val stored = dao.chat(chat.chatId.value)!!
            assertEquals(deep.toString(), stored.modelKey)
            assertTrue(stored.useLibrary)
            chat.close()
        }

    @Test fun aFirstMessageThatCantBeStoredLeavesNoChatAndGivesItsPictureBack() =
        runBlocking {
            install()
            val chat = engine.open(0, startModel = deep)
            eventually("the model") { chat.current.value == deep }
            val picture = staged("a.jpg")
            dao.beforeInsertMessage = { error("disk full") }
            assertNotNull(runCatching { chat.send("Look", listOf(picture)) }.exceptionOrNull())
            noChat(chat)
            assertTrue("the draft has its picture", images.draftFile(picture).exists())
            dao.beforeInsertMessage = {}
            assertTrue("and can be sent again", chat.send("Look", listOf(picture)))
            assertEquals(listOf("Look"), titles())
            chat.close()
        }

    @Test fun aFirstMessageWhosePictureIsGoneLeavesNoChat() =
        runBlocking {
            install()
            val chat = engine.open(0, startModel = deep)
            assertNotNull(runCatching { chat.send("Look", listOf("gone.jpg")) }.exceptionOrNull())
            noChat(chat)
            chat.close()
        }

    @Test fun twoFirstMessagesAtOnceMakeOneChat() =
        runBlocking {
            settings.setLastModel(swift.toString())
            val creating = gate()
            val gate = gate()
            dao.beforeInsertChat = {
                creating.complete(Unit)
                gate.await()
            }
            val chat = engine.open(0)
            val one = scope.async { chat.send("one") }
            creating.await()
            val two = scope.async { chat.send("two") }
            letAWrongActionLand()
            gate.complete(Unit)
            assertTrue(one.await() && two.await())
            assertEquals(listOf("one"), titles())
            assertEquals(listOf("one", "two"), dao.messagesOf(chat.chatId.value).map { it.text })
            chat.close()
        }

    @Test fun aSenderCancelledWhileItsChatIsMadeLeavesOneTheNextMessageJoins() =
        runBlocking {
            settings.setLastModel(swift.toString())
            val creating = gate()
            val gate = gate()
            dao.beforeInsertChat = {
                creating.complete(Unit)
                gate.await()
            }
            val chat = engine.open(0)
            val sent = scope.async { chat.send("one") }
            creating.await()
            sent.cancel()
            gate.complete(Unit)
            eventually("stored") { chat.chatId.value != 0L }
            assertTrue(chat.send("two"))
            assertEquals(listOf("one"), titles())
            chat.close()
        }

    @Test fun aChatThatIsGoneOpensAsANewOne() =
        runBlocking {
            install()
            val chat = engine.open(42)
            assertTrue("at once, before its lookup may have ended", chat.send("Hello"))
            assertEquals(listOf("Hello"), titles())
            assertEquals(dao.chat(chat.chatId.value)?.title, "Hello")
            chat.close()
        }

    @Test fun aMessageToAChatThatIsGoneIsStoredInANewOneEvenWhenItsScreenIsLeftDuringTheLookup() =
        runBlocking {
            install()
            val looking = gate()
            val gate = gate()
            dao.beforeChat = {
                looking.complete(Unit)
                gate.await()
            }
            val chat = engine.open(42)
            val sent = scope.async { chat.send("Hello") }
            looking.await()
            letAWrongActionLand()
            chat.close()
            gate.complete(Unit)
            assertTrue("taken", sent.await())
            assertEquals(listOf("Hello"), titles())
        }

    @Test fun aMessageToAChatDeletedWhileItIsOpenMakesNoNewChat() =
        runBlocking {
            val chat = answeredChat()
            val voice = chat.voiceChat()!!
            engine.delete(chat.chatId.value).join()
            assertFalse(chat.send("Still there?"))
            assertNotNull(runCatching { voice.append(NewMessage(MessageKind.User, "Hello?")) }.exceptionOrNull())
            assertEquals(emptyList<String>(), titles())
            chat.close()
        }

    @Test fun aRowIsRefusedWhileItsChatIsBeingDeleted() =
        runBlocking {
            // the delete has stopped the reply and waits for it to end: the chat's row is still there
            val stopped = gate()
            val end = gate()
            streamer = { _, _, _, _ ->
                flow {
                    try {
                        emit(ChatEvent.ContentDelta("slow"))
                        awaitCancellation()
                    } finally {
                        stopped.complete(Unit)
                        withContext(NonCancellable) { end.await() }
                    }
                }
            }
            val chat = newChat()
            val voice = chat.voiceChat()!!
            chat.send("go")
            eventually("streaming") { chat.streaming.value?.text == "slow" }
            val deleting = engine.delete(chat.chatId.value)
            stopped.await()
            assertNotNull(runCatching { voice.append(NewMessage(MessageKind.User, "Hello?")) }.exceptionOrNull())
            end.complete(Unit)
            deleting.join()
            assertEquals(emptyList<String>(), titles())
            chat.close()
        }

    @Test fun voiceModeCreatesTheChatWithItsFirstRowAndGoesOnInIt() =
        runBlocking {
            val chat = newChat()
            val voice = chat.voiceChat()!!
            assertEquals(swift, voice.key)
            noChat(chat)
            val first = voice.append(NewMessage(MessageKind.User, "What is a llama?"))
            assertEquals(first, dao.messagesOf(chat.chatId.value).single().id)
            // the screen closes the handle before voice mode stores the reply it stopped
            chat.close()
            voice.append(NewMessage(MessageKind.Assistant, "A camel's", state = MessageState.Stopped))
            assertEquals(listOf("What is a llama?"), titles())
            assertEquals(2, dao.messagesOf(chat.chatId.value).size)
        }

    @Test fun aSpokenReplyIsTitledOnceVoiceModeLetsTheModelGo() =
        runBlocking {
            val chat = newChat()
            val voice = chat.voiceChat()!!
            val hold = chat.holdModel()!!
            voice.append(NewMessage(MessageKind.User, ""))
            voice.append(NewMessage(MessageKind.Assistant, "half", state = MessageState.Stopped))
            voice.append(NewMessage(MessageKind.Assistant, "It is a camelid.", modelKey = "$swift"))
            letAWrongActionLand()
            assertTrue("voice mode has the model", asked.isEmpty())
            hold.release()
            assertTrue(askedFor(1).prompt.contains("Assistant: It is a camelid."))
            chat.close()
        }

    @Test fun aReplyWhoseQuestionCouldntBeKeptCreatesTheChat() =
        runBlocking {
            val chat = newChat()
            chat.voiceChat()!!.append(NewMessage(MessageKind.Assistant, "It is a camelid.", modelKey = "$swift"))
            assertEquals(listOf("Voice message"), titles())
            letAWrongActionLand()
            assertTrue("no model is loaded for a title", asked.isEmpty() && host.state.value == HostState.Idle)
            chat.close()
        }

    /** A send of [text] paused where its chat and its row are stored, before the handle knows the chat's id. */
    private inner class PausedFirstSend(val chat: ChatEngine.ChatHandle, text: String) {
        private val stored = gate()
        private val goOn = gate()
        val sent =
            run {
                dao.afterInsertMessage = {
                    stored.complete(Unit)
                    goOn.await()
                }
                scope.async { chat.send(text) }
            }

        suspend fun reached() {
            eventually("the first message is stored") { stored.isCompleted }
            assertEquals("the handle doesn't know its chat yet", 0L, chat.chatId.value)
        }

        fun goOn() = goOn.complete(Unit)
    }

    /** The model arrives on the phone, and the chat has seen it. */
    private suspend fun modelArrives(chat: ChatEngine.ChatHandle) {
        install()
        eventually("the model arrived") {
            chat.model.value.let { it is ChatModelState.Waking || it is ChatModelState.Ready } &&
                models.library.first().any { it.key == swift }
        }
        letAWrongActionLand()
    }

    @Test fun aModelThatArrivesWhileTheFirstMessageIsStoredAnswersItOnce() =
        runBlocking {
            settings.setLastModel(swift.toString())
            fake.reply { content("Hi.") }
            val chat = engine.open(0)
            eventually("its model isn't here yet") { chat.model.value is ChatModelState.Missing }
            val first = PausedFirstSend(chat, "Hello")
            first.reached()
            modelArrives(chat)
            // the bar offers Stop only while the chat is busy: nothing runs, and a Stop that comes anyway stops nothing
            assertFalse(chat.busy.value)
            assertFalse(engine.replying.value)
            chat.stop()
            first.goOn()
            assertTrue(first.sent.await())
            answered(chat, 1)
            letAWrongActionLand()
            assertEquals("answered once", 1, fake.chatRequests.size)
            assertEquals("in one chat", listOf("Hello"), titles())
            assertEquals(
                chats
                    .chats()
                    .first()
                    .single()
                    .id,
                chat.chatId.value,
            )
            val rows = dao.messagesOf(chat.chatId.value)
            assertEquals(listOf("user" to "done", "assistant" to "done"), rows.map { it.kind to it.state })
            chat.close()
        }

    @Test fun aStopAsTheFirstMessagesModelWakesKeepsItHeldAndNoQueuedPumpStartsItAgain() =
        runBlocking {
            val load = gate()
            onSource = {
                load.await()
                testHub.hub.installedModel(it)
            }
            settings.setLastModel(swift.toString())
            fake.reply { content("never") }
            val chat = engine.open(0)
            eventually("its model isn't here yet") { chat.model.value is ChatModelState.Missing }
            val first = PausedFirstSend(chat, "Hello")
            first.reached()
            modelArrives(chat)
            first.goOn()
            assertTrue(first.sent.await())
            eventually("waking") { chat.busy.value && host.state.value is HostState.Waking }
            // another model arrives: its pump waits behind the turn the Stop is about to end
            val other = HfModel.parse("unsloth/gemma-3-4b-it-qat-GGUF:Q4_K_M")
            testHub.install(swift, deep, other)
            models.changed()
            models.library.first { library -> library.any { it.key == other } }
            letAWrongActionLand()
            chat.stop()
            eventually("the turn ended") { !chat.busy.value }
            letAWrongActionLand()
            assertFalse("not started again", chat.busy.value)
            val row = dao.messagesOf(chat.chatId.value).single()
            assertEquals("Hello" to "held", row.text to row.state)
            chat.close()
        }
}
