package com.suhel.llamabro.chat

import com.suhel.llamabro.internal.JsonMergePatch

/**
 * Everything a chat request carries besides its messages and tools: what `Conversation` sends with every
 * request (`defaults { }`) and what one `send { }` changes. [ChatRequest] has the same options.
 */
public class RequestOptions internal constructor(
    /** `tool_choice`: whether the model may or must call a tool, or which one; null = `auto`. */
    public val toolChoice: ToolChoice?,
    /** `parallel_tool_calls`: whether the model may call several tools in one reply; null = the chat template's. */
    public val parallelToolCalls: Boolean?,
    /** `response_format`: constrains the reply to JSON; null = unconstrained. */
    public val responseFormat: ResponseFormat?,
    /** The sampling fields. */
    public val sampling: Sampling,
    /** The thinking controls. */
    public val reasoning: Reasoning,
    /** `stop`: strings at which generation stops; the matching string is not part of the output. */
    public val stop: List<String>,
    /**
     * A JSON object applied to the body last, as a JSON Merge Patch (RFC 7396): objects merge key by key, `null`
     * removes a key, anything else replaces. Any llama-server field the typed ones don't cover goes here.
     */
    public val extra: String?,
) {
    /** A copy with [configure] applied on top of these options. */
    public fun copy(configure: Builder.() -> Unit): RequestOptions = Builder(this).apply(configure).buildOptions()

    override fun equals(other: Any?): Boolean = other is RequestOptions && parts() == other.parts()

    override fun hashCode(): Int = parts().hashCode()

    override fun toString(): String =
        "RequestOptions(toolChoice=$toolChoice, parallelToolCalls=$parallelToolCalls, " +
            "responseFormat=$responseFormat, " +
            "sampling=$sampling, reasoning=$reasoning, stop=$stop, extra=$extra)"

    private fun parts() = listOf(toolChoice, parallelToolCalls, responseFormat, sampling, reasoning, stop, extra)

    /**
     * Mutable scope of `RequestOptions { }`, `defaults { }`, a send's options and [copy]. It starts from the
     * current options: assigning a property replaces it; `sampling { }` and `reasoning { }` add to it.
     */
    public open class Builder internal constructor(from: RequestOptions) {
        /** As [RequestOptions.toolChoice]. */
        public var toolChoice: ToolChoice? = from.toolChoice

        /** As [RequestOptions.parallelToolCalls]. */
        public var parallelToolCalls: Boolean? = from.parallelToolCalls

        /** As [RequestOptions.responseFormat]. */
        public var responseFormat: ResponseFormat? = from.responseFormat

        /** As [RequestOptions.sampling]. */
        public var sampling: Sampling = from.sampling

        /** As [RequestOptions.reasoning]. */
        public var reasoning: Reasoning = from.reasoning

        /** As [RequestOptions.stop]. */
        public var stop: List<String> = from.stop

        /**
         * See [RequestOptions.extra]. Checked when set: it must be a JSON object, and may not set `stream`,
         * `stream_options` or `return_progress`, which the SDK owns.
         * @throws IllegalArgumentException
         */
        public var extra: String? = from.extra
            set(value) {
                if (value != null) JsonMergePatch.checkPatch(value, OWNED)
                field = value
            }

        /** Sets [stop] to the given strings. */
        public fun stop(vararg stop: String) {
            this.stop = stop.toList()
        }

        /** Changes [sampling] in place: a second block adds to the first. */
        public fun sampling(configure: Sampling.Builder.() -> Unit) {
            sampling = sampling.copy(configure)
        }

        /** Changes [reasoning] in place. */
        public fun reasoning(configure: Reasoning.Builder.() -> Unit) {
            reasoning = reasoning.copy(configure)
        }

        internal fun buildOptions(): RequestOptions =
            RequestOptions(toolChoice, parallelToolCalls, responseFormat, sampling, reasoning, stop.toList(), extra)
    }

    /** [Default], options with nothing set. */
    public companion object {
        /** Nothing set: the model's and llama-server's defaults. */
        public val Default: RequestOptions =
            RequestOptions(null, null, null, Sampling.Default, Reasoning.Default, emptyList(), null)

        /** Body keys the SDK sets and `extra` may not touch. */
        internal val OWNED = setOf("stream", "stream_options", "return_progress")
    }
}

/** `RequestOptions { sampling { temperature = 0.2f }; stop("END") }`. */
public fun RequestOptions(configure: RequestOptions.Builder.() -> Unit): RequestOptions =
    RequestOptions.Default.copy(configure)
