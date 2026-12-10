package com.suhel.llamabro.conversation

import com.suhel.llamabro.chat.Timings
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * How full the context was after the last reply: `prompt_n + cache_n + predicted_n` from its timings, out of the
 * model's context size.
 * @property used the tokens in the context.
 * @property size the context size in tokens.
 */
public data class ContextUsage(public val used: Int, public val size: Int) {
    internal companion object {
        /** From a reply's or a pre-encode's [timings], in a context of [size] tokens. */
        fun of(timings: Timings, size: Int): ContextUsage =
            ContextUsage(timings.promptTokens + timings.cachedTokens + timings.predictedTokens, size)
    }
}

/**
 * What fills a conversation's context, in tokens, told apart the way tools/ui's context gauge does
 * ([Conversation.contextBreakdown],
 * [D274](https://github.com/whyisitworking/llama-bro/blob/main/docs/decisions.md#d274)). The server reports only the
 * whole, so the system prompt and the tools are counted as text with the model's tokenizer and the messages are what
 * is left of it: the parts are close, not exact.
 * @property systemPrompt the system prompt; 0 without one.
 * @property tools the definitions of the conversation's tools, as the model is given them; 0 without tools.
 * @property messages everything else in use: what the last request measured, less the two parts above. 0 before the
 *   first reply.
 * @property free the room left.
 * @property size the context size.
 */
public data class ContextBreakdown(
    public val systemPrompt: Int,
    public val tools: Int,
    public val messages: Int,
    public val free: Int,
    public val size: Int,
) {
    /** The tokens in use: before the first reply, the system prompt and the tools the context will open with. */
    public val used: Int get() = systemPrompt + tools + messages

    internal companion object {
        /**
         * tools/ui `useContextBreakdown`: [usage] split into the counted [systemPrompt] and [tools] and the rest.
         * Before the first turn nothing is in the context yet, and the fixed parts are what it will open with.
         */
        fun of(usage: ContextUsage, systemPrompt: Int, tools: Int): ContextBreakdown {
            val fixed = systemPrompt + tools
            val used = maxOf(usage.used, fixed)
            return ContextBreakdown(systemPrompt, tools, used - fixed, maxOf(0, usage.size - used), usage.size)
        }
    }
}

/**
 * What a [Conversation]'s context holds, as its requests measured it: every reply and pre-encode reports its timings
 * here. It also knows when that number no longer describes the history: after a compaction nothing has measured the
 * shortened history yet, so [tokens] is unknown until the next request does (tools/ui `contextTokensOf`, where a
 * compaction node without timings has no size).
 * @param size the context size in tokens.
 */
internal class ContextMeter(private val size: Int) {
    private val _usage = MutableStateFlow(ContextUsage(0, size))

    /** The last measurement, for the app: it keeps its value after a compaction until a request measures again. */
    val usage: StateFlow<ContextUsage> = _usage.asStateFlow()

    /** The tokens the history takes as a request last measured it; null while no request has measured it as it is. */
    @Volatile
    var tokens: Int? = null
        private set

    /** A reply's or a pre-encode's [timings]. */
    fun measured(timings: Timings) {
        val usage = ContextUsage.of(timings, size)
        _usage.value = usage
        tokens = usage.used
    }

    /** The history was cut to a summary: its size is unknown until the next request. */
    fun compacted() {
        tokens = null
    }
}
