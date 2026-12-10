package com.suhel.llamabro.chat

/** A chat message. */
public sealed interface Message {
    /**
     * Write it as `Message.System`: imported bare, `System` hides `java.lang.System`.
     * @property text the instructions the model follows.
     */
    public data class System(public val text: String) : Message

    /**
     * Text, images and audio from the user.
     * @property content the message's parts, in order.
     */
    public data class User(public val content: List<Content>) : Message

    /**
     * A reply: its text, its reasoning and the tools it called.
     * @property content the reply's text; null when the reply is only tool calls, in which case it is left out of
     *   the request.
     * @property reasoning the reply's reasoning, sent as `reasoning_content`; null for none.
     * @property toolCalls the tools the model called, in order.
     */
    public data class Assistant(
        public val content: String?,
        public val reasoning: String? = null,
        public val toolCalls: List<ToolCall> = emptyList(),
    ) : Message

    /**
     * A tool's result for the call [toolCallId].
     * @property content the result as the model reads it.
     */
    public data class ToolResult(public val toolCallId: String, public val content: String) : Message

    /**
     * A compaction node, appended to `Conversation.messages` the way tools/ui stores it: the
     * summary of everything before it except the last [keptSteps] steps, which the model still reads as written.
     * Never sent as-is: the model sees the summary framed as a user message, then the kept steps, then what
     * follows the node.
     * @property summary the summary of everything before the kept steps.
     * @property keptSteps the steps before the node the model still reads as written.
     * @property toolActivity what the tool calls the summary replaced acted on; the model reads it after the summary.
     */
    public data class Compaction(
        public val summary: String,
        public val keptSteps: Int = 0,
        public val toolActivity: ToolActivity = ToolActivity(),
    ) : Message

    /** Short ways to write a message. */
    public companion object {
        /** A [System] message with [text]. */
        public fun system(text: String): Message = System(text)

        /** A [User] message of one [Content.Text]. */
        public fun user(text: String): Message = User(listOf(Content.Text(text)))

        /** A [User] message of [content], in order. */
        public fun user(vararg content: Content): Message = User(content.toList())
    }
}
