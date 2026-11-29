package com.suhel.llamabro.spi

import com.suhel.llamabro.Endpoint
import com.suhel.llamabro.InternalLlamaBroApi
import com.suhel.llamabro.LlamaBroException
import com.suhel.llamabro.Model
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow

/**
 * [Model.rawRequest] for a server in front of the model
 * ([D163](https://github.com/whyisitworking/llama-bro/blob/main/docs/decisions.md#d163)):
 * llama-server's status and body bytes as its handler wrote them, SSE `event:` lines and JSON error bodies
 * included, where `rawRequest` keeps only `data:` payloads and fails on an error status.
 * One [RawPart.Head] first, then the [RawPart.Body] parts; the flow ends when the response does.
 * An error status is a head and its body, not an exception. Cancelling the collector cancels the request; a closed
 * model fails the flow with [LlamaBroException.ModelClosed], as `rawRequest` does.
 */
@InternalLlamaBroApi
public fun Model.exchange(
    endpoint: Endpoint,
    body: ByteArray,
    params: Map<String, String> = emptyMap(),
): Flow<RawPart> =
    flow {
        var headSent = false
        requestStatused(endpoint, body, params).collect { chunk ->
            if (!headSent) {
                headSent = true
                emit(RawPart.Head(chunk.status, contentTypeOf(endpoint, body, chunk.status)))
            }
            if (chunk.bytes.isNotEmpty()) emit(RawPart.Body(chunk.bytes))
        }
    }

/**
 * The content type of `/metrics`, as upstream sets it (`server-context.cpp`): [exchange] reports it in a
 * [RawPart.Head], and a server answering that route itself uses the same string.
 */
@InternalLlamaBroApi
public const val METRICS_CONTENT_TYPE: String = "text/plain; version=0.0.4"

/** What [exchange] emits. */
@InternalLlamaBroApi
public sealed interface RawPart {
    /**
     * First: the status llama-server answered and its content type (`text/event-stream` when it streams).
     *
     * @property status the HTTP status.
     * @property contentType the response's content type.
     */
    public data class Head(val status: Int, val contentType: String) : RawPart

    /**
     * The body's bytes as the handler produced them, SSE framing included.
     *
     * @property bytes the bytes.
     */
    public class Body(public val bytes: ByteArray) : RawPart
}
