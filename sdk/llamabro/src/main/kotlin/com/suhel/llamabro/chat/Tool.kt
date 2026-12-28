package com.suhel.llamabro.chat

/**
 * A function the model may call. [parametersSchema] is a JSON Schema object, as a string.
 * @property name the name the model calls it by.
 * @property description what it does, for the model.
 */
public data class Tool(public val name: String, public val description: String, public val parametersSchema: String) {
    /** Constructors by another name. */
    public companion object {
        /** A [Tool] of [name], [description] and [parametersSchema]. */
        public fun function(name: String, description: String, parametersSchema: String): Tool =
            Tool(name, description, parametersSchema)
    }
}

/**
 * OpenAI's `tool_choice`, passed to llama-server as it is. How far it is enforced depends on the model's chat
 * format: at llama.cpp b12979, Qwen3.5 with thinking on can reply without a call under [Required] or [Function], and
 * with thinking off [Function] doesn't keep it from calling the other tools
 * ([F218](https://github.com/whyisitworking/llama-bro/blob/main/docs/research/findings.md#f218)). Since b13729
 * llama-server also ends the last user message, as the model reads it, with a sentence saying so for [None] and
 * [Function] ([D297](https://github.com/whyisitworking/llama-bro/blob/main/docs/decisions.md#d297)).
 */
public sealed interface ToolChoice {
    /** The model decides. */
    public data object Auto : ToolChoice

    /** No tool calls. */
    public data object None : ToolChoice

    /** Asks for at least one tool call. */
    public data object Required : ToolChoice

    /**
     * Asks for a call to this tool only.
     * @property name the tool's name.
     */
    public data class Function(public val name: String) : ToolChoice
}

/**
 * A tool call made by the model. [argumentsJson] is the raw arguments string, which may not be valid JSON.
 * @property id the id a [Message.ToolResult] names as its [Message.ToolResult.toolCallId].
 * @property name the name of the tool called.
 */
public data class ToolCall(public val id: String, public val name: String, public val argumentsJson: String)
