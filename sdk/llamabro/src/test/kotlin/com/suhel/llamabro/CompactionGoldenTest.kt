package com.suhel.llamabro

import com.suhel.llamabro.chat.Content
import com.suhel.llamabro.chat.Message
import com.suhel.llamabro.chat.ToolActivity
import com.suhel.llamabro.chat.ToolCall
import com.suhel.llamabro.conversation.Compaction
import com.suhel.llamabro.conversation.CompactionPlanner
import com.suhel.llamabro.conversation.ToolActivities
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Test

/**
 * Differential test against llama.cpp's own tools/ui code: 400 seeded random message lists, and 200 more whose
 * assistant messages call tools, each run through upstream's compaction.ts and its harness's tool activity by
 * sdk/scripts/tools-ui/gen-compaction-golden.mjs (node, no build), replayed here through the Kotlin port. Regenerate
 * the golden after a llama.cpp upgrade (sdk/scripts/check.sh does).
 */
class CompactionGoldenTest {
    private data class Row(val type: String, val role: String, val content: String, val kept: Int)

    private fun str(o: JsonObject, k: String) = (o[k] as JsonPrimitive).content

    private fun toMessage(o: JsonObject): Message =
        when (str(o, "type")) {
            "system" -> Message.System(str(o, "content"))

            "compaction" -> Message.Compaction(str(o, "content"), (o["kept"] as? JsonPrimitive)?.int ?: 0)

            else -> {
                when (str(o, "role")) {
                    "user" -> Message.user(str(o, "content"))
                    "assistant" -> Message.Assistant(str(o, "content"))
                    "tool" -> Message.ToolResult(str(o, "id"), str(o, "content"))
                    else -> error("unexpected role in golden: $o")
                }
            }
        }

    /** A Kotlin message in the golden's terms (tools/ui keeps the framed node's compaction type and user role). */
    private fun row(m: Message): Row =
        when (m) {
            is Message.System -> Row("system", "system", m.text, 0)
            is Message.User -> Row("text", "user", (m.content.single() as Content.Text).text, 0)
            is Message.Assistant -> Row("text", "assistant", m.content!!, 0)
            is Message.ToolResult -> Row("text", "tool", m.content, 0)
            is Message.Compaction -> Row("compaction", "user", m.summary, m.keptSteps)
        }

    private val golden by lazy {
        Json.parseToJsonElement(
            javaClass.classLoader!!.getResource("tools-ui/compaction-golden.json")!!.readText(),
        ) as JsonObject
    }

    private fun int(o: JsonObject, k: String) = o[k]!!.jsonPrimitive.int

    private fun strings(o: JsonObject, k: String) = (o[k] as JsonArray).map { it.jsonPrimitive.content }

    private fun rows(view: JsonElement?) =
        (view as JsonArray).map {
            it as JsonObject
            Row(str(it, "type"), str(it, "role"), str(it, "content"), (it["kept"] as? JsonPrimitive)?.int ?: 0)
        }

    private fun activity(o: JsonObject) =
        ToolActivity(
            modified = strings(o, "modified"),
            read = strings(o, "read"),
            searched = strings(o, "searched"),
            commands = strings(o, "commands"),
            commandCount = int(o, "commandCount"),
            tools = (o["tools"] as JsonObject).mapValues { it.value.jsonPrimitive.int },
        )

    /** A message of the tool corpus, whose assistant messages hold their calls as tools/ui stores them. */
    private fun toToolMessage(o: JsonObject): Message =
        when {
            str(o, "type") == "compaction" -> {
                Message.Compaction(
                    str(o, "content"),
                    (o["kept"] as? JsonPrimitive)?.int ?: 0,
                    (o["toolActivity"] as? JsonObject)?.let(::activity) ?: ToolActivity(),
                )
            }

            str(o, "role") == "assistant" -> {
                Message.Assistant(
                    str(o, "content"),
                    (o["reasoningContent"] as? JsonPrimitive)?.content,
                    (o["toolCalls"] as? JsonPrimitive)
                        ?.content
                        ?.let { calls ->
                            (Json.parseToJsonElement(calls) as JsonArray).map {
                                val function = (it as JsonObject)["function"] as JsonObject
                                ToolCall(str(it, "id"), str(function, "name"), str(function, "arguments"))
                            }
                        }.orEmpty(),
                )
            }

            else -> toMessage(o)
        }

    @Test
    fun theConstantsAreUpstreams() {
        assertEquals(Compaction.CONTEXT_TEMPLATE, str(golden, "contextTemplate"))
        assertEquals(Compaction.DEFAULT_PROMPT, str(golden, "defaultPrompt"))
        assertEquals(Compaction.DEFAULT_PRESERVED_STEPS, int(golden, "defaultPreservedSteps"))
        assertEquals(Compaction.RETAINED_CONTEXT_PERCENT, int(golden, "retainedContextPercent"))
        assertEquals(Compaction.CHARS_PER_TOKEN, int(golden, "charsPerToken"))
        assertEquals(Compaction.DEFAULT_BUDGET_PERCENT, int(golden, "defaultBudgetPercent"))
        assertEquals(Compaction.OVERFLOW_KEPT_STEPS, int(golden, "overflowKeptSteps"))
    }

    @Test
    fun everyToolActivityCaseMatchesUpstream() {
        val cases = golden["activityCases"] as JsonArray
        assertEquals(200, cases.size)
        cases.forEachIndexed { i, c ->
            c as JsonObject
            val messages = (c["messages"] as JsonArray).map { toToolMessage(it as JsonObject) }
            val recorded = ToolActivities.of(messages)
            assertEquals("case $i: activity", activity(c["activity"] as JsonObject), recorded)
            assertEquals("case $i: activity as text", str(c, "activityText"), ToolActivities.format(recorded))
            val view = CompactionPlanner.modelView(messages)
            assertEquals("case $i: view", rows(c["view"]), view.map { row(it) })
            assertEquals("case $i: tokens", int(c, "tokens"), CompactionPlanner.estimateTokens(messages))
            val tailTokens = (c["tailTokens"] as? JsonPrimitive)?.takeIf { it !is JsonNull }?.int
            assertEquals(
                "case $i: kept steps",
                int(c, "kept"),
                CompactionPlanner.keptSteps(view, int(c, "maxSteps"), tailTokens),
            )
            assertEquals(
                "case $i: kept steps after an overflow",
                int(c, "overflowKept"),
                CompactionPlanner.overflowKeptSteps(view, int(c, "kept")),
            )
        }
    }

    @Test
    fun everyThresholdCaseMatchesUpstream() {
        val cases = golden["thresholdCases"] as JsonArray
        assertEquals(200, cases.size)
        cases.forEachIndexed { i, c ->
            c as JsonObject
            val threshold =
                CompactionPlanner.threshold(int(c, "contextTotal"), int(c, "budgetPercent"), int(c, "maxTokens"))
            assertEquals("case $i: threshold", int(c, "threshold"), threshold)
            // ui/apps/chat `shouldAutoCompact`
            assertEquals("case $i: compacts", c["compact"]!!.jsonPrimitive.boolean, int(c, "used") >= threshold)
        }
    }

    @Test
    fun everyGoldenCaseMatchesUpstream() {
        val cases = golden["cases"] as JsonArray
        assertEquals(400, cases.size)
        cases.forEachIndexed { i, c ->
            c as JsonObject
            val messages = (c["messages"] as JsonArray).map { toMessage(it as JsonObject) }
            val preserve = c["preserve"]!!.jsonPrimitive.int
            val view = CompactionPlanner.modelView(messages)
            if (c["viewIsInput"]!!.jsonPrimitive.boolean) assertSame("case $i: view", messages, view)
            assertEquals("case $i: view", rows(c["view"]), view.map { row(it) })
            val cut = c["cut"].let { if (it == null || it is JsonNull) null else it.jsonPrimitive.int }
            assertEquals("case $i: cut", cut, CompactionPlanner.cutIndex(view, preserve))
            assertEquals(
                "case $i: canCompact",
                c["canCompact"]!!.jsonPrimitive.boolean,
                CompactionPlanner.canCompact(messages, preserve),
            )
        }
    }
}
