package com.suhel.llamabro.chat

/**
 * An OpenAI-shaped chat request, sent to llama-server's `/v1/chat/completions` handler: messages, tools and
 * [options]. Unset fields are left out, so the GGUF's and llama-server's defaults apply
 * ([D18](https://github.com/whyisitworking/llama-bro/blob/main/docs/decisions.md#d18)).
 *
 * ```
 * val request = ChatRequest {
 *     messages(Message.system("Be brief."), Message.user("Hi!"))
 *     sampling { temperature = 0.2f }
 *     reasoning { enableThinking = false }
 *     extra = """{"n_probs": 3}"""
 * }
 * ```
 */
public class ChatRequest internal constructor(
    /** The conversation so far, in order. */
    public val messages: List<Message>,
    /** The functions the model may call. */
    public val tools: List<Tool>,
    // everything else (sampling, reasoning, format, stop, tool choice, extra), read through the getters below
    internal val options: RequestOptions,
) {
    /** As [RequestOptions.toolChoice]. */
    public val toolChoice: ToolChoice? get() = options.toolChoice

    /** As [RequestOptions.parallelToolCalls]. */
    public val parallelToolCalls: Boolean? get() = options.parallelToolCalls

    /** As [RequestOptions.responseFormat]. */
    public val responseFormat: ResponseFormat? get() = options.responseFormat

    /** As [RequestOptions.sampling]. */
    public val sampling: Sampling get() = options.sampling

    /** As [RequestOptions.reasoning]. */
    public val reasoning: Reasoning get() = options.reasoning

    /** As [RequestOptions.stop]. */
    public val stop: List<String> get() = options.stop

    /** As [RequestOptions.extra]. */
    public val extra: String? get() = options.extra

    /** A copy with [configure] applied on top of this request. */
    public fun copy(configure: Builder.() -> Unit): ChatRequest = Builder(this).apply(configure).build()

    override fun equals(other: Any?): Boolean =
        other is ChatRequest && other.messages == messages && other.tools == tools && other.options == options

    override fun hashCode(): Int = listOf(messages, tools, options).hashCode()

    override fun toString(): String = "ChatRequest(messages=$messages, tools=$tools, options=$options)"

    /** Mutable scope of `ChatRequest { }` and [copy]: the [RequestOptions] scope plus messages and tools. */
    public class Builder internal constructor(from: ChatRequest) : RequestOptions.Builder(from.options) {
        /** As [ChatRequest.messages]. */
        public var messages: List<Message> = from.messages

        /** As [ChatRequest.tools]. */
        public var tools: List<Tool> = from.tools

        /** Sets [messages] to the given ones. */
        public fun messages(vararg messages: Message) {
            this.messages = messages.toList()
        }

        /** Sets [tools] to the given ones. */
        public fun tools(vararg tools: Tool) {
            this.tools = tools.toList()
        }

        internal fun build(): ChatRequest = ChatRequest(messages.toList(), tools.toList(), buildOptions())
    }

    internal companion object {
        val EMPTY = ChatRequest(emptyList(), emptyList(), RequestOptions.Default)
    }
}

/** Builds a [ChatRequest]; see its example. */
public fun ChatRequest(configure: ChatRequest.Builder.() -> Unit): ChatRequest = ChatRequest.EMPTY.copy(configure)
