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
