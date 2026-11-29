package com.suhel.llamabro.server

/** Where a [LlamaBroServer] is. */
public sealed interface ServerState {
    /** Not listening: before [LlamaBroServer.start], and after [LlamaBroServer.stop] or a start that was cancelled. */
    public data object Stopped : ServerState

    /** [LlamaBroServer.start] is binding the port. */
    public data object Starting : ServerState

    /** Listening on [port], the real one when the config asked for 0. */
    public data class Serving internal constructor(val port: Int) : ServerState

    /**
     * [LlamaBroServer.start] could not bind, e.g. the port is in use.
     *
     * @property reason What the bind threw.
     */
    public data class Failed internal constructor(val reason: Throwable) : ServerState
}

/**
 * What the server did, for an app's request log.
 *
 * Each event's constructor is public, so an app can build one to test its own log: a result an app must fake while no
 * testing artifact exists keeps a public constructor
 * ([D206](https://github.com/whyisitworking/llama-bro/blob/main/docs/decisions.md#d206)).
 */
public sealed interface ServerEvent {
    /**
     * A request to a model route or an audio route began; a [RequestEnded] with the same [id] follows. The constructor
     * is public for the reason given at [ServerEvent].
     *
     * @property id This request's number, shared with its [RequestEnded]; counted from 1 for the life of the
     *   [LlamaBroServer].
     * @property client The client's address.
     * @property method The HTTP method.
     * @property path The request path, without the query.
     * @property userAgent The `User-Agent` header, or null when the client sent none.
     */
    public data class RequestStarted(
        val id: Long,
        val client: String,
        val method: String,
        val path: String,
        val userAgent: String?,
    ) : ServerEvent

    /**
     * A request that [RequestStarted] announced has ended. The token counts come from the final `timings` or `usage`
     * object when the body has one, else null. The constructor is public for the reason given at [ServerEvent].
     *
     * @property id The [RequestStarted.id] of the request.
     * @property status The HTTP status the client got; 500 when nothing was answered.
     * @property millis How long the request took, in milliseconds.
     * @property promptTokens With `timings`, the prompt tokens processed (`timings.prompt_n`), which leaves out cached
     *   ones; without them, `usage`'s prompt count, which is the whole prompt; with neither, null.
     * @property predictedTokens Tokens generated, or null.
     */
    public data class RequestEnded(
        val id: Long,
        val status: Int,
        val millis: Long,
        val promptTokens: Int?,
        val predictedTokens: Int?,
    ) : ServerEvent

    /**
     * A request turned away before it reached a model. The constructor is public for the reason given at
     * [ServerEvent].
     *
     * @property client The client's address.
     * @property path The request path, without the query.
     * @property status The HTTP status the client got.
     * @property reason Why, in a few words for a log; it may differ from the message the client got.
     */
    public data class Rejected(val client: String, val path: String, val status: Int, val reason: String) :
        ServerEvent
}
