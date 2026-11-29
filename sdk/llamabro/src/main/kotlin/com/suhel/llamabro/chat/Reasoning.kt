package com.suhel.llamabro.chat

/**
 * Thinking controls: `reasoning_format`, `reasoning_budget_tokens`, `reasoning_budget_message` (server-schema.cpp)
 * and the chat template's `enable_thinking` (sent in `chat_template_kwargs`). null = llama-server's default.
 *
 * Build one with `Reasoning { enableThinking = false }`; change one with [copy].
 */
public class Reasoning internal constructor(
    /** `reasoning_format`: how llama-server returns the model's reasoning. */
    public val format: ReasoningFormat?,
    /** `reasoning_budget_tokens`: the reasoning budget in tokens: -1 for unrestricted, 0 for immediate end. */
    public val budgetTokens: Int?,
    /** Text inserted when the budget runs out, before the model is made to stop thinking. */
    public val budgetMessage: String?,
    /** The chat template's `enable_thinking`, sent in `chat_template_kwargs`. */
    public val enableThinking: Boolean?,
) {
    /** A copy with [configure] applied on top of this one's values. */
    public fun copy(configure: Builder.() -> Unit): Reasoning = Builder(this).apply(configure).build()

    override fun equals(other: Any?): Boolean = other is Reasoning && parts() == other.parts()

    override fun hashCode(): Int = parts().hashCode()

    override fun toString(): String =
        "Reasoning(format=$format, budgetTokens=$budgetTokens, budgetMessage=$budgetMessage, enableThinking=$enableThinking)"

    private fun parts() = listOf(format, budgetTokens, budgetMessage, enableThinking)

    /** Mutable scope of `Reasoning { }` and [copy]. */
    public class Builder internal constructor(from: Reasoning) {
        /** As [Reasoning.format]. */
        public var format: ReasoningFormat? = from.format

        /** As [Reasoning.budgetTokens]. */
        public var budgetTokens: Int? = from.budgetTokens

        /** As [Reasoning.budgetMessage]. */
        public var budgetMessage: String? = from.budgetMessage

        /** As [Reasoning.enableThinking]. */
        public var enableThinking: Boolean? = from.enableThinking

        internal fun build(): Reasoning = Reasoning(format, budgetTokens, budgetMessage, enableThinking)
    }

    /** [Default], a reasoning with nothing set. */
    public companion object {
        /** Nothing set: the model's and llama-server's defaults. */
        public val Default: Reasoning = Reasoning(null, null, null, null)
    }
}

/** `Reasoning { enableThinking = false }`. */
public fun Reasoning(configure: Reasoning.Builder.() -> Unit): Reasoning = Reasoning.Default.copy(configure)

/** llama-server's `reasoning_format` names: `auto`, `none`, `deepseek`. */
public enum class ReasoningFormat(internal val wire: String) {
    /** `auto`, llama-server's default. */
    Auto("auto"),

    /** `none`: leaves the thoughts unparsed in `message.content`. */
    None("none"),

    /** `deepseek`: puts the thoughts in `message.reasoning_content`. */
    DeepSeek("deepseek"),
}
