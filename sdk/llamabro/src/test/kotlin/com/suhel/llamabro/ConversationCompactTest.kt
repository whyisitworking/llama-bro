package com.suhel.llamabro

import com.suhel.llamabro.chat.ChatEvent
import com.suhel.llamabro.chat.FinishReason
import com.suhel.llamabro.chat.Message
import com.suhel.llamabro.chat.ToolActivity
import com.suhel.llamabro.chat.ToolCall
import com.suhel.llamabro.conversation.Compaction
import com.suhel.llamabro.conversation.ContextUsage
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ConversationCompactTest {
    private fun obj(body: String) = Json.parseToJsonElement(body) as JsonObject

    private fun messagesOf(body: String): List<String> = (obj(body)["messages"] as JsonArray).map { it.toString() }

    private fun isPreEncode(body: String) = body.contains("\"n_predict\":0")

    /** Scripted chat replies; pre-encode requests stay open until [releasePreEncode]. */
    private class Harness(val engine: FakeEngine, val model: Model, replies: List<List<String>>) {
        private val queue = ArrayDeque(replies)
        val preEncodes = mutableListOf<FakeRequest>()

        init {
            engine.model.onRequest = { r ->
                when {
                    r.endpoint == "chat" && r.body.contains("\"n_predict\":0") -> {
                        synchronized(preEncodes) {
                            preEncodes +=
                                r
                        }
                    }

                    r.endpoint == "chat" -> {
                        queue.removeFirst().forEach { r.chunk(it) }
                        r.done()
                    }

                    r.endpoint == "slots" -> {
                        r.chunk("""[{"id":0,"is_processing":false}]""")
                        r.done()
                    }

                    else -> {
                        r.chunk("{}")
                        r.done()
                    }
                }
            }
        }

        val chatBodies get() = engine.model.chatBodies.filterNot { it.contains("\"n_predict\":0") }

        suspend fun awaitPreEncode(n: Int = 1): FakeRequest =
            withContext(Dispatchers.Default) {
                withTimeout(5_000) {
                    while (synchronized(preEncodes) { preEncodes.size } < n) delay(5)
                    synchronized(preEncodes) { preEncodes[n - 1] }
                }
            }
    }

    private suspend fun harness(vararg replies: List<String>): Harness {
        val engine = FakeEngine()
        val model = testLlamaBro(engine).loadModel(ModelSource.file("/m.gguf"))
        return Harness(engine, model, replies.toList())
    }

    private suspend fun threeTurns(h: Harness) =
        h.model
            .conversation(system = "sys") {
                defaults { sampling { temperature = 0.2f } }
                tool("get_weather", "w", """{"type":"object"}""")
            }.also { c ->
                c.send("u1").toList()
                c.send("u2").toList()
                c.send("u3").toList()
            }

    /** Chat requests answer from [replies] in order; a reply of null is a context overflow. */
    private fun FakeEngine.answers(vararg replies: List<String>?) {
        val queue = ArrayDeque(replies.toList())
        model.onRequest = { r ->
            when {
                r.endpoint == "chat" && isPreEncode(r.body) -> r.chunk("{}")

                r.endpoint == "chat" -> {
                    val next = queue.removeFirst()
                    if (next ==
                        null
                    ) {
                        r.chunk(Replies.exceed(9000, 8192), status = 400)
                    } else {
                        next.forEach { r.chunk(it) }
                    }
                }

                else -> r.chunk("{}")
            }
            r.done()
        }
    }

    @Test
    fun autoCompactSummarisesAndAnswersInTheSameSend() =
        runTest {
            val engine = FakeEngine()
            val model = testLlamaBro(engine).loadModel(ModelSource.file("/m.gguf"))
            val turns = (1..6).map { Replies.text("a$it") }.toTypedArray()
            engine.answers(*turns, null, Replies.text("the summary"), Replies.text("the answer"))
            val chat = model.conversation { autoCompact = true }
            (1..6).forEach { chat.send("u$it").toList() }
            val events = chat.send("u7").toList()
            // the summary is history, not the reply: only the answer streams
            assertEquals(
                "the answer",
                events.filterIsInstance<ChatEvent.ContentDelta>().joinToString("") { it.delta },
            )
            assertEquals(1, events.filterIsInstance<ChatEvent.Done>().size)
            // after an overflow only the latest step stays as written: the sizes that let the request out were wrong
            assertTrue(chat.messages.value.any { it == Message.Compaction("the summary", 1) })
            assertEquals(Message.Assistant("the answer"), chat.messages.value.last())
        }

    @Test
    fun autoCompactKeepsTheSendsTurnLimit() =
        runTest {
            val engine = FakeEngine()
            val model = testLlamaBro(engine).loadModel(ModelSource.file("/m.gguf"))
            val turns = (1..6).map { Replies.text("a$it") }.toTypedArray()
            val call = { id: String -> Replies.toolCalls(Triple(id, "get_weather", """{"city":"Paris"}""")) }
            // u7's first reply calls the tool, its second overflows; after the summary two more replies call it
            engine.answers(
                *turns,
                call("c1"),
                null,
                Replies.text("the summary"),
                call("c2"),
                call("c3"),
                Replies.text("over"),
            )
            val chat =
                model.conversation {
                    autoCompact = true
                    maxTurns = 3
                    tool("get_weather", "w", """{"type":"object"}""") { "sunny" }
                }
            (1..6).forEach { chat.send("u$it").toList() }
            val done =
                chat
                    .send("u7")
                    .toList()
                    .filterIsInstance<ChatEvent.Done>()
                    .last()
            // three replies in one send, the compaction between them notwithstanding
            assertEquals(FinishReason.TurnLimit, done.reason)
            assertTrue(chat.messages.value.none { it == Message.Assistant("over") })
        }

    @Test
    fun autoCompactWithNothingToCompactStillFails() =
        runTest {
            val engine = FakeEngine()
            val model = testLlamaBro(engine).loadModel(ModelSource.file("/m.gguf"))
            // the one step is all there is to summarise, as in tools/ui, and its summary request overflows too
            engine.answers(null, null)
            val chat = model.conversation { autoCompact = true }
            val e = runCatching { chat.send("a very long document").toList() }.exceptionOrNull()
            assertTrue("$e", e is LlamaBroException.ContextExceeded)
            assertEquals(Message.user("a very long document"), chat.messages.value.last())
        }

    @Test
    fun summaryRequestSharesChatPrefix() =
        runTest {
            val h = harness(Replies.text("a1"), Replies.text("a2"), Replies.text("a3"), Replies.text("the summary"))
            val chat = threeTurns(h)
            chat.compact(preservedSteps = 2).toList()
            val chatBody = h.chatBodies[2]
            val summaryBody = h.chatBodies[3]
            // view = sys u1 a1 u2 a2 u3 a3; the last 2 steps (u3, a3) are preserved, so the cut is at u3
            assertEquals(
                messagesOf(chatBody).take(5) +
                    """{"role":"user","content":${Json.encodeToString(
                        JsonPrimitive(Compaction.DEFAULT_PROMPT),
                    )}}""",
                messagesOf(summaryBody),
            )
            assertEquals(obj(chatBody) - "messages", obj(summaryBody) - "messages")
            assertEquals(Message.Compaction("the summary", 2), chat.messages.value.last())
        }

    @Test
    fun truncatedSummaryRollsBack() =
        runTest {
            val h =
                harness(
                    Replies.text("a1"),
                    Replies.text("a2"),
                    Replies.text("a3"),
                    Replies.text("cut off", finish = "length"),
                )
            val chat = threeTurns(h)
            val before = chat.messages.value
            val e = runCatching { chat.compact(preservedSteps = 2).toList() }.exceptionOrNull()
            assertTrue("$e", e is LlamaBroException.CompactionTruncated)
            assertEquals(before, chat.messages.value)
        }

    @Test
    fun nextSendUsesModelView() =
        runTest {
            val h =
                harness(
                    Replies.text("a1"),
                    Replies.text("a2"),
                    Replies.text("a3"),
                    Replies.text("S"),
                    Replies.text("a4"),
                )
            val chat = threeTurns(h)
            chat.compact(preservedSteps = 2).toList()
            chat.send("u4").toList()
            val framed = Compaction.CONTEXT_TEMPLATE.replace(Compaction.SUMMARY_PLACEHOLDER, "S")
            assertEquals(
                listOf(
                    """{"role":"system","content":"sys"}""",
                    """{"role":"user","content":${Json.encodeToString(
                        JsonPrimitive(framed),
                    )}}""",
                    """{"role":"user","content":"u3"}""",
                    """{"role":"assistant","content":"a3"}""",
                    """{"role":"user","content":"u4"}""",
                ),
                messagesOf(h.chatBodies.last()),
            )
        }

    @Test
    fun preEncodeSentAndCancelledBySend() =
        runTest {
            val h =
                harness(
                    Replies.text("a1"),
                    Replies.text("a2"),
                    Replies.text("a3"),
                    Replies.text("S"),
                    Replies.text("a4"),
                )
            val chat = threeTurns(h)
            chat.compact(preservedSteps = 2).toList()
            val pre = h.awaitPreEncode()
            val body = obj(pre.body)
            assertEquals("0", body["n_predict"].toString())
            assertEquals("false", body["stream"].toString())
            assertTrue(body.containsKey("tools"))
            chat.send("u4").toList()
            val nextMessages = messagesOf(h.chatBodies.last())
            assertEquals(messagesOf(pre.body), nextMessages.dropLast(1)) // the pre-encode warmed the very prefix
            assertEquals(1, pre.cancelCount)
        }

    @Test
    fun preEncodeAfterReplyWhenEnabled() =
        runTest {
            val h = harness(Replies.text("a1"))
            val chat = h.model.conversation { preEncodeAfterReply = true }
            chat.send("u1").toList()
            val pre = h.awaitPreEncode()
            assertEquals(
                listOf("""{"role":"user","content":"u1"}""", """{"role":"assistant","content":"a1"}"""),
                messagesOf(pre.body),
            )
        }

    /**
     * tools/ui keeps one pre-encode controller for the whole store, so a send in any chat cancels it. On a one-slot
     * phone a pre-encode left running from chat A would delay chat B's reply by a whole prefill.
     */
    @Test
    fun preEncodeOfOneConversationCancelledByAnother() =
        runTest {
            val h = harness(Replies.text("a1"), Replies.text("b1"))
            val a = h.model.conversation { preEncodeAfterReply = true }
            a.send("u1").toList()
            val pre = h.awaitPreEncode()
            h.model
                .conversation()
                .send("other chat")
                .toList()
            assertEquals(1, pre.cancelCount)
        }

    /**
     * A pre-encode whose slots answer [slotBusy]; its own reply carries timings of 27 tokens. [onPreEncode] runs when
     * a pre-encode request reaches the engine.
     */
    private suspend fun answeredPreEncode(
        slotBusy: Boolean,
        slotsStatus: Int = 200,
        onPreEncode: () -> Unit = {},
    ): Pair<FakeEngine, Model> {
        val engine = FakeEngine()
        engine.model.onRequest = { r ->
            when {
                r.endpoint == "chat" && isPreEncode(r.body) -> {
                    onPreEncode()
                    r.chunk("""{"choices":[],"timings":{"predicted_n":0,"cache_n":20,"prompt_n":7}}""")
                    r.done()
                }

                r.endpoint == "chat" -> {
                    Replies.text("a1").forEach { r.chunk(it) }
                    r.done()
                }

                r.endpoint == "slots" -> {
                    if (slotsStatus >= 400) {
                        r.chunk(
                            """{"error":{"code":$slotsStatus,"message":"slots disabled","type":"not_supported_error"}}""",
                            slotsStatus,
                        )
                    } else {
                        r.chunk("""[{"id":0,"is_processing":$slotBusy}]""")
                    }
                    r.done()
                }

                else -> {
                    r.chunk("{}")
                    r.done()
                }
            }
        }
        return engine to testLlamaBro(engine).loadModel(ModelSource.file("/m.gguf"))
    }

    /** tools/ui reads the pre-encode's timings too: they are the context the next turn starts from. */
    @Test
    fun preEncodeTimingsUpdateContextUsage() =
        runTest {
            val (_, model) = answeredPreEncode(slotBusy = false)
            val chat = model.conversation { preEncodeAfterReply = true }
            chat.send("u1").toList()
            withContext(Dispatchers.Default) {
                withTimeout(5_000) { while (chat.contextUsage.value.used != 27) delay(5) }
            }
            assertEquals(ContextUsage(27, 8192), chat.contextUsage.value)
        }

    /** tools/ui areAllSlotsIdle: a busy slot means another request runs, and a pre-encode would only delay it. */
    @Test
    fun noPreEncodeWhileASlotIsBusy() =
        runTest {
            val preEncoded = CompletableDeferred<Unit>()
            val (engine, model) = answeredPreEncode(slotBusy = true, onPreEncode = { preEncoded.complete(Unit) })
            val chat = model.conversation { preEncodeAfterReply = true }
            chat.send("u1").toList()
            withContext(Dispatchers.Default) {
                withTimeout(5_000) {
                    while (engine.model.requests.none { it.endpoint == "slots" && it.terminal }) delay(5)
                }
                // the background pre-encode job has ended once the model is closed: nothing it would send is pending
                model.closeAndJoin()
            }
            assertFalse(preEncoded.isCompleted)
            assertTrue(engine.model.chatBodies.none { isPreEncode(it) })
            assertEquals(ContextUsage(13, 8192), chat.contextUsage.value)
        }

    /** tools/ui chat.service.ts:102: `/slots` answering an error (it needs `--slots`) counts as idle. */
    @Test
    fun aSlotsErrorCountsAsIdleSoThePreEncodeRuns() =
        runTest {
            val (_, model) = answeredPreEncode(slotBusy = true, slotsStatus = 501)
            val chat = model.conversation { preEncodeAfterReply = true }
            chat.send("u1").toList()
            withContext(Dispatchers.Default) {
                withTimeout(5_000) { while (chat.contextUsage.value.used != 27) delay(5) }
            }
            assertEquals(ContextUsage(27, 8192), chat.contextUsage.value)
        }

    @Test
    fun closingTheModelCancelsAPendingPreEncode() =
        runTest {
            val h = harness(Replies.text("a1"))
            h.model
                .conversation { preEncodeAfterReply = true }
                .send("u1")
                .toList()
            val pre = h.awaitPreEncode()
            h.model.closeAndJoin()
            assertTrue(pre.terminal)
        }

    @Test
    fun restoredCompactedConversationSendsIdenticalRequest() =
        runTest {
            val h =
                harness(
                    Replies.text("a1"),
                    Replies.text("a2"),
                    Replies.text("a3"),
                    Replies.text("S"),
                    Replies.text("x1"),
                    Replies.text("x2"),
                )
            val chat = threeTurns(h)
            chat.compact(preservedSteps = 2).toList()
            val saved = chat.toJson()
            chat.send("x").toList()
            val restored =
                h.model.restoreConversation(saved) {
                    tool("get_weather", "w", """{"type":"object"}""")
                }
            restored.send("x").toList()
            val bodies = h.chatBodies
            assertEquals(bodies[bodies.size - 2], bodies.last())
        }

    @Test
    fun aCompactionKeepsWhatItsToolCallsActedOnAndTheNextOneCarriesItOver() =
        runTest {
            val h = harness(Replies.text("S"), Replies.text("a4"), Replies.text("S2"))
            val chat =
                h.model.conversation(
                    history =
                        listOf(
                            Message.user("u1"),
                            Message.Assistant(
                                null,
                                toolCalls =
                                    listOf(
                                        ToolCall("c1", "read_file", """{"path":"src/a.kt"}"""),
                                        ToolCall("c2", "get_weather", """{"city":"Paris"}"""),
                                    ),
                            ),
                            Message.ToolResult("c1", "fun a()"),
                            Message.ToolResult("c2", "sunny"),
                            Message.Assistant("a1"),
                            Message.user("u2"),
                            Message.Assistant(
                                null,
                                toolCalls =
                                    listOf(
                                        ToolCall("c3", "edit_file", """{"path":"src/a.kt"}"""),
                                        ToolCall("c4", "exec_shell_command", """{"command":"./gradlew test"}"""),
                                    ),
                            ),
                            Message.ToolResult("c3", "ok"),
                            Message.ToolResult("c4", "passed"),
                            Message.Assistant("a2"),
                            Message.user("u3"),
                            Message.Assistant("a3"),
                        ),
                )
            chat.compact(preservedSteps = 2).toList()
            // a file read and then edited is listed once, as modified
            val activity =
                ToolActivity(
                    modified = listOf("src/a.kt"),
                    commands = listOf("./gradlew test"),
                    commandCount = 1,
                    tools = mapOf("get_weather" to 1),
                )
            assertEquals(Message.Compaction("S", 2, activity), chat.messages.value.last())

            chat.send("u4").toList()
            val framed =
                Compaction.CONTEXT_TEMPLATE.replace(
                    Compaction.SUMMARY_PLACEHOLDER,
                    "S\n\nTool activity so far:\n- Files modified: src/a.kt\n- Commands run: `./gradlew test`\n" +
                        "- Other tools: get_weather",
                )
            assertEquals(
                listOf(
                    """{"role":"user","content":${Json.encodeToString(JsonPrimitive(framed))}}""",
                    """{"role":"user","content":"u3"}""",
                    """{"role":"assistant","content":"a3"}""",
                    """{"role":"user","content":"u4"}""",
                ),
                messagesOf(h.chatBodies.last()),
            )

            // no call since the first compaction: the second node holds what the first recorded
            chat.compact(preservedSteps = 0).toList()
            assertEquals(Message.Compaction("S2", 0, activity), chat.messages.value.last())
            assertEquals(
                chat.messages.value,
                h.model
                    .restoreConversation(chat.toJson())
                    .messages.value,
            )
        }

    @Test
    fun aCompactionKeepsOnlyTheStepsThatFitTheirShareOfTheContext() =
        runTest {
            val h = harness(Replies.text("S"))
            // a fifth of the fake model's 8192 tokens is 1638, about 6552 characters: one long reply fits, two do not
            val long = "x".repeat(5000)
            val chat =
                h.model.conversation(
                    history =
                        listOf(
                            Message.user("u1"),
                            Message.Assistant("a1"),
                            Message.user("u2"),
                            Message.Assistant(long),
                            Message.user("u3"),
                            Message.Assistant(long),
                        ),
                )
            assertTrue(chat.canCompact(preservedSteps = 6))
            chat.compact(preservedSteps = 4).toList()
            assertEquals(Message.Compaction("S", 2), chat.messages.value.last())
            // the reply too long to keep is summarised with what came before it
            assertEquals(5, messagesOf(h.chatBodies.single()).size)
        }

    /** Twelve steps, so a compaction that keeps the default ten has two to summarise. */
    private val twelveSteps = (1..6).flatMap { listOf(Message.user("u$it"), Message.Assistant("a$it")) }

    private val summaryInstruction =
        """{"role":"user","content":${Json.encodeToString(JsonPrimitive(Compaction.DEFAULT_PROMPT))}}"""

    private val framedSummary =
        """{"role":"user","content":${
            Json.encodeToString(
                JsonPrimitive(Compaction.CONTEXT_TEMPLATE.replace(Compaction.SUMMARY_PLACEHOLDER, "S")),
            )
        }}"""

    // The fake model's context is 8192 tokens, so the default budget of 80% is 6553.

    @Test
    fun atItsBudgetAConversationCompactsBeforeTheNextMessageGoesOut() =
        runTest {
            val h =
                harness(
                    Replies.text("b1", timings = Replies.timings(6400, 0, 40)),
                    Replies.text("S"),
                    Replies.text("b2"),
                )
            val chat = h.model.conversation(history = twelveSteps) { autoCompact = true }
            chat.send("q1").toList()
            assertEquals(1, h.chatBodies.size)
            // 6440 measured, and about 151 tokens for the message: past 6553
            val question = "q2 " + "x".repeat(600)
            val events = chat.send(question).toList()

            assertEquals(3, h.chatBodies.size)
            assertEquals(summaryInstruction, messagesOf(h.chatBodies[1]).last())
            // the message goes out after the summary, with the ten steps kept as written
            val sent = messagesOf(h.chatBodies[2])
            assertEquals(framedSummary, sent.first())
            assertEquals(12, sent.size)
            assertEquals("b2", events.filterIsInstance<ChatEvent.ContentDelta>().joinToString("") { it.delta })
            assertEquals(
                listOf(Message.Compaction("S", 10), Message.user(question), Message.Assistant("b2")),
                chat.messages.value.takeLast(3),
            )
        }

    @Test
    fun belowItsBudgetOrWithAutoCompactOffNothingIsCompacted() =
        runTest {
            val question = "q2 " + "x".repeat(600)
            val below = harness(Replies.text("b1", timings = Replies.timings(6000, 0, 40)), Replies.text("b2"))
            below.model.conversation(history = twelveSteps) { autoCompact = true }.also {
                it.send("q1").toList()
                it.send(question).toList()
                assertTrue(it.messages.value.none { m -> m is Message.Compaction })
            }
            val off = harness(Replies.text("b1", timings = Replies.timings(6400, 0, 40)), Replies.text("b2"))
            off.model.conversation(history = twelveSteps).also {
                it.send("q1").toList()
                it.send(question).toList()
                assertTrue(it.messages.value.none { m -> m is Message.Compaction })
            }
        }

    @Test
    fun aLowerBudgetCompactsSooner() =
        runTest {
            val h =
                harness(
                    Replies.text("b1", timings = Replies.timings(4100, 0, 40)),
                    Replies.text("S"),
                    Replies.text("b2"),
                )
            val chat =
                h.model.conversation(history = twelveSteps) {
                    autoCompact = true
                    autoCompactBudgetPercent = 50
                }
            chat.send("q1").toList()
            // half of 8192 is 4096: the reply alone is past it, so the run compacts as it ends
            assertEquals(Message.Compaction("S", 10), chat.messages.value.last())
            val e = runCatching { h.model.conversation { autoCompactBudgetPercent = 0 } }.exceptionOrNull()
            assertTrue("$e", e is IllegalArgumentException)
        }

    @Test
    fun atItsBudgetAConversationCompactsBetweenTheRequestsOfAToolLoop() =
        runTest {
            val h =
                harness(
                    Replies.toolCalls(Triple("c1", "lookup", "{}"), timings = Replies.timings(6400, 0, 20)),
                    Replies.text("S"),
                    Replies.text("done", timings = Replies.timings(900, 0, 5)),
                )
            val chat =
                h.model.conversation(history = twelveSteps) {
                    autoCompact = true
                    // about 250 tokens, which the reply's timings have not counted: 6420 measured, 6670 with it
                    tool("lookup", "Looks things up", """{"type":"object"}""") { "r".repeat(1000) }
                }
            val events = chat.send("q").toList()

            assertEquals(3, h.chatBodies.size)
            assertEquals(summaryInstruction, messagesOf(h.chatBodies[1]).last())
            // the next request reads from the summary and still holds the call and its result as written
            val next = messagesOf(h.chatBodies[2])
            assertEquals(framedSummary, next.first())
            assertTrue(next.last(), next.last().startsWith("""{"role":"tool""""))
            assertEquals(1, events.filterIsInstance<ChatEvent.Done>().size)
            assertEquals(
                listOf("Compaction", "Assistant"),
                chat.messages.value
                    .takeLast(2)
                    .map { it::class.simpleName },
            )
        }

    @Test
    fun atItsBudgetAConversationCompactsAfterARunAndPreEncodesTheShorterHistory() =
        runTest {
            val h = harness(Replies.text("b1", timings = Replies.timings(6600, 0, 40)), Replies.text("S"))
            val chat = h.model.conversation(history = twelveSteps) { autoCompact = true }
            val events = chat.send("q1").toList()

            // the answer is the reply; the summary is history, written after the reply's Done
            assertEquals("b1", events.filterIsInstance<ChatEvent.ContentDelta>().joinToString("") { it.delta })
            assertTrue(events.last() is ChatEvent.Done)
            assertEquals(Message.Compaction("S", 10), chat.messages.value.last())
            assertEquals(framedSummary, messagesOf(h.awaitPreEncode().body).first())
        }

    @Test
    fun aCompactionAtTheBudgetThatFailsIsSkipped() =
        runTest {
            val h =
                harness(
                    Replies.text("b1", timings = Replies.timings(6400, 0, 40)),
                    Replies.text("cut off", finish = "length"),
                    Replies.text("b2"),
                )
            val chat = h.model.conversation(history = twelveSteps) { autoCompact = true }
            chat.send("q1").toList()
            val question = "q2 " + "x".repeat(600)
            chat.send(question).toList()
            // the summary was cut by the output limit: the history stays whole and the message still goes out
            assertEquals(3, h.chatBodies.size)
            assertTrue(chat.messages.value.none { it is Message.Compaction })
            assertEquals(Message.Assistant("b2"), chat.messages.value.last())
        }

    @Test
    fun afterAnApprovalAConversationAtItsBudgetCompactsBeforeItsNextRequest() =
        runTest {
            val h =
                harness(
                    Replies.toolCalls(Triple("c1", "lookup", "{}"), timings = Replies.timings(6400, 0, 20)),
                    Replies.text("S"),
                    Replies.text("done", timings = Replies.timings(900, 0, 5)),
                )
            val chat =
                h.model.conversation(history = twelveSteps) {
                    autoCompact = true
                    tool("lookup", "Looks things up", """{"type":"object"}""", requiresApproval = true) {
                        "r".repeat(1000)
                    }
                }
            chat.send("q").toList()
            assertEquals(1, h.chatBodies.size)
            // the approved call's result is not in the reply's measure: 6420 measured, about 250 more with it
            chat.approve("c1").toList()

            assertEquals(3, h.chatBodies.size)
            assertEquals(summaryInstruction, messagesOf(h.chatBodies[1]).last())
            assertEquals(framedSummary, messagesOf(h.chatBodies[2]).first())
            assertEquals(Message.Assistant("done"), chat.messages.value.last())
        }

    @Test
    fun aBlankSummaryIsNoCompactionSoTheReplyIsStillPreEncoded() =
        runTest {
            val h = harness(Replies.text("b1", timings = Replies.timings(6600, 0, 40)), Replies.text("  "))
            val chat =
                h.model.conversation(history = twelveSteps) {
                    autoCompact = true
                    preEncodeAfterReply = true
                }
            chat.send("q1").toList()
            // the run ended at its budget and asked for a summary, which came back blank: no node, and the reply
            // is pre-encoded as it would be without a compaction
            assertEquals(2, h.chatBodies.size)
            assertTrue(chat.messages.value.none { it is Message.Compaction })
            assertEquals("""{"role":"assistant","content":"b1"}""", messagesOf(h.awaitPreEncode().body).last())
        }
}
