package com.suhel.llamabro.chat

/**
 * llama-server's per-request `timings`. Draft fields are set only when something was drafted.
 * @property promptTokens the prompt tokens the request processed (`prompt_n`), not counting [cachedTokens].
 * @property cachedTokens the prompt tokens it reused from the cache (`cache_n`).
 * @property promptPerSecond the prompt tokens processed per second (`prompt_per_second`).
 * @property predictedTokens the tokens it generated (`predicted_n`).
 * @property predictedPerSecond the generation speed in tokens per second (`predicted_per_second`).
 * @property draftTokens the tokens a draft proposed (`draft_n`); null when nothing was drafted.
 * @property draftAccepted how many of them the model accepted (`draft_n_accepted`); null when nothing was drafted.
 */
public data class Timings internal constructor(
    public val promptTokens: Int,
    public val cachedTokens: Int,
    public val promptPerSecond: Double,
    public val predictedTokens: Int,
    public val predictedPerSecond: Double,
    public val draftTokens: Int?,
    public val draftAccepted: Int?,
)

/**
 * OpenAI `usage`.
 * @property promptTokens the prompt's token count (`prompt_tokens`).
 * @property completionTokens the tokens the model generated (`completion_tokens`).
 */
public data class Usage internal constructor(public val promptTokens: Int, public val completionTokens: Int)
