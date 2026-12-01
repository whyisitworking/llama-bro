package com.suhel.llamabro

import com.suhel.llamabro.chat.ChatRequest
import com.suhel.llamabro.chat.Content
import com.suhel.llamabro.chat.Message
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class TokenCountTest {
    private val engine = FakeEngine()

    private suspend fun model() = testLlamaBro(engine).loadModel(ModelSource.file("/m.gguf"))

    private fun body(request: FakeRequest) = Json.parseToJsonElement(request.body) as JsonObject

    /** Answers counts with [tokens] and anything else as a chat. */
    private fun counts(tokens: Int) {
        engine.model.onRequest = { r ->
            if (r.endpoint == "count_tokens") {
                r.chunk("""{"object":"response.input_tokens","input_tokens":$tokens}""")
            } else {
                Replies.text("ok").forEach { r.chunk(it) }
            }
            r.done()
        }
    }

    /** What both requests hold, less what only a streamed chat has. */
    private fun prompt(request: FakeRequest): JsonObject =
        JsonObject(body(request) - setOf("stream", "stream_options", "return_progress"))

    @Test
    fun aRequestIsCountedWithoutStreaming() =
        runTest {
            counts(42)
            val count = model().countTokens(ChatRequest { messages(Message.user("How long is this?")) })
            assertEquals(42, count)
            val request = engine.model.requests.single()
            assertEquals("count_tokens", request.endpoint)
            assertFalse(request.body, "stream" in body(request))
        }

    @Test
    fun aConversationCountsWhatItWouldSendAndChangesNothing() =
        runTest {
            counts(42)
            val chat =
                model().conversation(system = "Be brief.") {
                    tool("clock", "The time", """{"type":"object","properties":{}}""") { "12:00" }
                }
            chat.send("Hi").toList()
            val before = chat.messages.value
            val photo = Content.Image(byteArrayOf(9, 8, 7), "image/png")
            val count = chat.countTokens("What is this?", photo) { reasoning { enableThinking = true } }
            assertEquals(42, count)
            assertEquals(before, chat.messages.value)

            chat.send("What is this?", photo) { reasoning { enableThinking = true } }.toList()
            val counted = engine.model.requests.single { it.endpoint == "count_tokens" }
            val sent = engine.model.requests.last { it.endpoint == "chat" }
            assertEquals(prompt(sent), prompt(counted))
            assertEquals(sent.attachments.size, counted.attachments.size)
            assertTrue(counted.body, "clock" in counted.body && "Be brief." in counted.body)
        }

    @Test
    fun anAttachmentThatCantBeSentCantBeCounted() =
        runTest {
            counts(42)
            val chat = model().conversation()
            val missing = Content.Image(MediaSource.file(File("/no/such.png").path))
            val error = runCatching { chat.countTokens("What is this?", missing) }.exceptionOrNull()
            assertTrue("$error", error is LlamaBroException.InvalidRequest)
            assertEquals(emptyList<Message>(), chat.messages.value)
        }

    @Test
    fun aReplyWithNoCountIsAnError() =
        runTest {
            engine.model.onRequest = { r ->
                r.chunk("{}")
                r.done()
            }
            val request = ChatRequest { messages(Message.user("Hi")) }
            val error = runCatching { model().countTokens(request) }.exceptionOrNull()
            assertTrue("$error", error is LlamaBroException.ServerError)
        }
}
