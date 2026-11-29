package com.suhel.llamabro.chat

/**
 * What a chat stream emits, in order. Exactly one [Done], last. Sealed so `when` over it is exhaustive; the set is
 * final at 1.0 ([D26](https://github.com/whyisitworking/llama-bro/blob/main/docs/decisions.md#d26)).
 */
public sealed interface ChatEvent {
    /**
     * Prefill progress (llama-server's `prompt_progress`).
     * @property processed the prompt tokens in the slot so far (`processed`).
     * @property total the prompt's token count (`total`).
     * @property cached the prompt tokens reused from the cache (`cache`).
     * @property timeMs the milliseconds since the request's prompt processing began (`time_ms`).
     */
    public data class PromptProgress(
        public val processed: Int,
        public val total: Int,
        public val cached: Int,
        public val timeMs: Long,
    ) : ChatEvent

    /**
     * The next piece of the reply's reasoning (`reasoning_content`).
     * @property delta the piece's text.
     */
    public data class ReasoningDelta(public val delta: String) : ChatEvent

    /**
     * The next piece of the reply's text (`content`).
     * @property delta the piece's text.
     */
    public data class ContentDelta(public val delta: String) : ChatEvent

    /**
     * A complete tool call. All calls of a reply arrive together, just before [Done]. In `Conversation`'s loop each
     * call is announced when the loop reaches it
     * ([D62](https://github.com/whyisitworking/llama-bro/blob/main/docs/decisions.md#d62)), so calls after an approval
     * stop are announced only when the loop continues.
     * @property call the call: its id, the tool's name and the raw arguments.
     */
    public data class ToolCallReceived(public val call: ToolCall) : ChatEvent

    /**
     * A tool call's result, as sent to the model. Emitted only by `Conversation`'s agent loop.
     * @property callId the id of the [ToolCall] this answers.
     * @property name the name of the tool that was called.
     * @property result the text the model sees: the handler's return, or an `Error: …` text
     *   ([D62](https://github.com/whyisitworking/llama-bro/blob/main/docs/decisions.md#d62)).
     * @property error the exception a handler threw when the model got the generic `Error: the tool failed` instead of
     *   its message, so the app can log or show it; or the `cause` of an `LbToolError` that has one, which the model
     *   never sees; null otherwise, including for an `LbToolError` without a cause, whose message the model
     *   already has.
     */
    public data class ToolResult(
        public val callId: String,
        public val name: String,
        public val result: String,
        public val error: Throwable? = null,
    ) : ChatEvent

    /**
     * The end of a reply.
     * @property reason why the reply ended.
     * @property timings the timings of the last model request; null when there is none.
     * @property usage the token counts of the last model request; null when there is none.
     * @property abort the `LbToolAbort` a tool threw when [reason] is [FinishReason.ToolAborted]; null otherwise.
     */
    public data class Done internal constructor(
        public val reason: FinishReason,
        public val timings: Timings?,
        public val usage: Usage?,
        public val abort: LbToolAbort? = null,
    ) : ChatEvent
}

/**
 * Why a reply ended. The set is final at 1.0
 * ([D26](https://github.com/whyisitworking/llama-bro/blob/main/docs/decisions.md#d26)). [TurnLimit], [ToolCallsPending]
 * and [ToolAborted] come only from `Conversation`'s agent loop: [ToolCallsPending] when a call waits for the app's
 * result, [ToolAborted] when a tool threw `LbToolAbort`
 * ([D62](https://github.com/whyisitworking/llama-bro/blob/main/docs/decisions.md#d62); the exception is `Done.abort`).
 */
public enum class FinishReason {
    /** The model finished its reply without a limit (llama-server's `stop`). */
    Stop,

    /** A limit cut the reply off (llama-server's `length`). */
    Length,

    /** The reply made tool calls (llama-server's `tool_calls`). */
    ToolCalls,

    /** The agent loop made the maximum number of model requests in one flow and stopped before another. */
    TurnLimit,

    /** A tool call waits for the app's approval or result. */
    ToolCallsPending,

    /** A tool threw `LbToolAbort`. */
    ToolAborted,
}
