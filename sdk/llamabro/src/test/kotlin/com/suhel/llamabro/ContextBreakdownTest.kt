package com.suhel.llamabro

import com.suhel.llamabro.conversation.ContextBreakdown
import com.suhel.llamabro.conversation.ContextUsage
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ContextBreakdownTest {
    private fun obj(body: String) = Json.parseToJsonElement(body) as JsonObject

    /** Chat requests take [replies] in order; `/tokenize` answers [tokens] ids for the content it is asked about. */
    private fun FakeEngine.script(tokens: (String) -> Int, vararg replies: List<String>) {
        val queue = ArrayDeque(replies.toList())
        model.onRequest = { r ->
            when (r.endpoint) {
                "chat" -> queue.removeFirst().forEach { r.chunk(it) }

                "tokenize" ->
                    r.chunk(
                        """{"tokens":${List(tokens(obj(r.body)["content"]!!.jsonPrimitive.content)) { it }}}""",
                    )

                else -> r.chunk("{}")
            }
            r.done()
        }
    }

    @Test
    fun theSystemPromptAndTheToolsAreCountedOnceAndTheMessagesAreTheRest() =
        runTest {
            val engine = FakeEngine()
            val model = testLlamaBro(engine).loadModel(ModelSource.file("/m.gguf"))
            engine.script(
                tokens = { if (it == "You are terse.") 12 else 30 },
                Replies.text("a1", timings = Replies.timings(500, 0, 20)),
            )
            val chat =
                model.conversation(system = "You are terse.") {
                    tool("get_weather", "Weather for a city", """{"type":"object"}""")
                }
            // before the first reply the context holds nothing: the fixed parts are what it will open with
            assertEquals(ContextBreakdown(12, 30, messages = 0, free = 8150, size = 8192), chat.contextBreakdown())
            assertEquals(42, chat.contextBreakdown().used)

            chat.send("hi").toList()
            assertEquals(ContextBreakdown(12, 30, messages = 478, free = 7672, size = 8192), chat.contextBreakdown())

            // counted with the tokenizer, each part once: the prompt as written, the tools as the model is given them
            val counted = engine.model.requests.filter { it.endpoint == "tokenize" }
            val sent = engine.model.requests.single { it.endpoint == "chat" }
            assertEquals(
                listOf("You are terse.", obj(sent.body)["tools"].toString()),
                counted.map { obj(it.body)["content"]!!.jsonPrimitive.content },
            )
        }

    @Test
    fun withoutASystemPromptOrToolsNothingIsCounted() =
        runTest {
            val engine = FakeEngine()
            val model = testLlamaBro(engine).loadModel(ModelSource.file("/m.gguf"))
            engine.script(
                tokens = { error("nothing to count") },
                Replies.text("a1", timings = Replies.timings(90, 0, 10)),
            )
            val chat = model.conversation(system = "  ")
            chat.send("hi").toList()
            assertEquals(ContextBreakdown(0, 0, messages = 100, free = 8092, size = 8192), chat.contextBreakdown())
            assertTrue(engine.model.requests.none { it.endpoint == "tokenize" })
        }

    @Test
    fun aMeasureBelowTheFixedPartsLeavesNoMessagesAndAFullContextNoRoom() {
        assertEquals(ContextBreakdown(40, 60, 0, 900, 1000), ContextBreakdown.of(ContextUsage(30, 1000), 40, 60))
        assertEquals(ContextBreakdown(40, 60, 950, 0, 1000), ContextBreakdown.of(ContextUsage(1050, 1000), 40, 60))
    }
}
