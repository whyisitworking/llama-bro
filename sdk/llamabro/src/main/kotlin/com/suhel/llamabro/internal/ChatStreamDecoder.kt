package com.suhel.llamabro.internal

import com.suhel.llamabro.chat.ChatEvent
import com.suhel.llamabro.chat.FinishReason
import com.suhel.llamabro.chat.Timings
import com.suhel.llamabro.chat.ToolCall
import com.suhel.llamabro.chat.Usage
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.longOrNull

/**
 * Turns `chat.completion.chunk` payloads into [ChatEvent]s. Content and reasoning are emitted per delta;
 * tool calls are accumulated by `index` (OpenAI streaming shape, as compare.py's rebuild_chat does) and
 * emitted by [finish] in index order just before [ChatEvent.Done].
 */
internal class ChatStreamDecoder {
    /** The chunk `id`; `Conversation.endReasoning` sends it with `reasoning_end`. */
    @Volatile
    var completionId: String? = null
        private set

    private class PendingCall(
        var id: String = "",
        val name: StringBuilder = StringBuilder(),
        val args: StringBuilder = StringBuilder(),
    )

    private val calls = sortedMapOf<Int, PendingCall>()
    private var finishReason: String? = null
    private var timings: Timings? = null
    private var usage: Usage? = null

    fun accept(payload: String): List<ChatEvent> {
        val o = Json.parseToJsonElement(payload) as? JsonObject ?: return emptyList()
        o.stringOrNull("id")?.let { completionId = it }
        val events =
            buildList<ChatEvent> {
                (o["prompt_progress"] as? JsonObject)?.let { add(promptProgress(it)) }
                (o["choices"] as? JsonArray)?.forEach { choice -> (choice as? JsonObject)?.let { acceptChoice(it) } }
            }
        (o["timings"] as? JsonObject)?.let { timings = timingsOf(it) }
        (o["usage"] as? JsonObject)?.let {
            usage =
                Usage(
                    promptTokens = it.intOrNull("prompt_tokens") ?: 0,
                    completionTokens = it.intOrNull("completion_tokens") ?: 0,
                )
        }
        return events
    }

    private fun promptProgress(p: JsonObject) =
        ChatEvent.PromptProgress(
            processed = p.intOrNull("processed") ?: 0,
            total = p.intOrNull("total") ?: 0,
            cached = p.intOrNull("cache") ?: 0,
            timeMs = (p["time_ms"] as? JsonPrimitive)?.longOrNull ?: 0,
        )

    /** One choice of a chunk: text and reasoning become events, tool call pieces are gathered, the reason is kept. */
    private fun MutableList<ChatEvent>.acceptChoice(choice: JsonObject) {
        val delta = choice["delta"] as? JsonObject
        if (delta != null) {
            delta
                .stringOrNull(
                    "reasoning_content",
                )?.takeIf { it.isNotEmpty() }
                ?.let { add(ChatEvent.ReasoningDelta(it)) }
            delta.stringOrNull("content")?.takeIf { it.isNotEmpty() }?.let { add(ChatEvent.ContentDelta(it)) }
            (delta["tool_calls"] as? JsonArray)?.forEach { (it as? JsonObject)?.let(::acceptToolCallPiece) }
        }
        choice.stringOrNull("finish_reason")?.let { finishReason = it }
    }

    /** A tool call arrives in pieces, one per chunk, keyed by its index; the pieces are joined as they come. */
    private fun acceptToolCallPiece(piece: JsonObject) {
        val call = calls.getOrPut(piece.intOrNull("index") ?: 0) { PendingCall() }
        piece.stringOrNull("id")?.let { if (it.isNotEmpty()) call.id = it }
        (piece["function"] as? JsonObject)?.let { fn ->
            fn.stringOrNull("name")?.let { call.name.append(it) }
            fn.stringOrNull("arguments")?.let { call.args.append(it) }
        }
    }

    /** The tool calls, then [ChatEvent.Done]. Call once, after the stream ends. */
    fun finish(): List<ChatEvent> {
        val received =
            calls.values.map {
                ChatEvent.ToolCallReceived(
                    ToolCall(it.id, it.name.toString(), it.args.toString()),
                )
            }
        val reason =
            when (finishReason) {
                "length" -> FinishReason.Length
                "tool_calls" -> FinishReason.ToolCalls
                else -> if (calls.isNotEmpty()) FinishReason.ToolCalls else FinishReason.Stop
            }
        return received + ChatEvent.Done(reason, timings, usage)
    }

    companion object {
        /**
         * llama-server's `timings` object; a chat stream's last chunk carries it, and so does a pre-encode's reply,
         * which reads it here too.
         */
        fun timingsOf(t: JsonObject) =
            Timings(
                promptTokens = t.intOrNull("prompt_n") ?: 0,
                cachedTokens = t.intOrNull("cache_n") ?: 0,
                promptPerSecond = (t["prompt_per_second"] as? JsonPrimitive)?.doubleOrNull ?: 0.0,
                predictedTokens = t.intOrNull("predicted_n") ?: 0,
                predictedPerSecond = (t["predicted_per_second"] as? JsonPrimitive)?.doubleOrNull ?: 0.0,
                draftTokens = t.intOrNull("draft_n"),
                draftAccepted = t.intOrNull("draft_n_accepted"),
            )
    }
}
