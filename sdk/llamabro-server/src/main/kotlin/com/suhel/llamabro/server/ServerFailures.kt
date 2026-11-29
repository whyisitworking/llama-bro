package com.suhel.llamabro.server

import com.suhel.llamabro.LlamaBroException
import io.ktor.http.HttpStatusCode
import io.ktor.server.application.ApplicationCall

/** A failure as the client sees it: the HTTP status, llama-server's error type, and that type's own fields. */
internal class FailureReply(val status: HttpStatusCode, val type: String, val extra: Map<String, Int> = emptyMap())

/**
 * What the SDK raised, as the client sees it, for every route that calls it. One mapping, upstream's
 * (`format_error_response` in llama.cpp's `server-common.cpp`): a [LlamaBroException.ServerError] keeps the status it
 * came with; a request the model refused keeps its status (400 `invalid_request_error`, or upstream's 401, 403 or 404
 * for `authentication_error`, `permission_error`, `not_found_error`, D205), a setting it can't take is 400
 * `invalid_request_error`, and a prompt that doesn't fit 400 `exceed_context_size_error` with its counts; not
 * supported is 501 `not_supported_error`; a closed or unavailable model 503 `unavailable_error`; an embedding input
 * over the batch 500 `server_error`, as upstream sends it. Null for what isn't ours to answer.
 */
internal fun failureReply(failure: Throwable): FailureReply? =
    when (failure) {
        is LlamaBroException.ServerError -> serverFailure(failure.httpStatus)

        is LlamaBroException.ModelClosed, is LlamaBroException.Unavailable ->
            FailureReply(
                HttpStatusCode.ServiceUnavailable,
                ErrorType.UNAVAILABLE,
            )

        is LlamaBroException.NotSupported -> FailureReply(HttpStatusCode.NotImplemented, ErrorType.NOT_SUPPORTED)

        is LlamaBroException.ContextExceeded -> {
            val counts =
                listOfNotNull(
                    failure.promptTokens?.let { "n_prompt_tokens" to it },
                    failure.contextSize?.let { "n_ctx" to it },
                ).toMap()
            FailureReply(HttpStatusCode.BadRequest, ErrorType.EXCEED_CONTEXT_SIZE, counts)
        }

        is LlamaBroException.InvalidRequest ->
            FailureReply(
                HttpStatusCode.fromValue(failure.httpStatus),
                typeFor(failure.httpStatus),
            )

        is IllegalArgumentException, is IllegalStateException ->
            FailureReply(
                HttpStatusCode.BadRequest,
                ErrorType.INVALID_REQUEST,
            )

        is LlamaBroException -> {
            // includes InputTooLong: upstream's send_error for it is ERROR_TYPE_SERVER
            FailureReply(HttpStatusCode.InternalServerError, ErrorType.SERVER)
        }

        else -> null
    }

/** Answers with [failureReply]'s status and type, and reports the status to [onStatus]; rethrows what isn't ours. */
internal suspend fun ApplicationCall.respondFailure(failure: Throwable, onStatus: (Int) -> Unit) {
    val reply = failureReply(failure) ?: throw failure
    onStatus(reply.status.value)
    val message =
        when (failure) {
            is LlamaBroException.ModelClosed -> "the model was closed"
            else -> failure.message ?: "the request failed"
        }
    respondError(reply.status, message, reply.type, reply.extra)
}

// the inverse of upstream's format_error_response for the statuses it gives the three request errors
private fun typeFor(httpStatus: Int): String =
    when (httpStatus) {
        HttpStatusCode.Unauthorized.value -> ErrorType.AUTHENTICATION
        HttpStatusCode.Forbidden.value -> ErrorType.PERMISSION
        HttpStatusCode.NotFound.value -> ErrorType.NOT_FOUND
        else -> ErrorType.INVALID_REQUEST
    }

// a ServerError with a 2xx status is a reply the SDK couldn't read: the server's fault
private fun serverFailure(httpStatus: Int): FailureReply =
    when {
        httpStatus < MIN_ERROR_STATUS -> FailureReply(HttpStatusCode.InternalServerError, ErrorType.SERVER)
        httpStatus < MIN_SERVER_STATUS -> FailureReply(HttpStatusCode.fromValue(httpStatus), ErrorType.INVALID_REQUEST)
        else -> FailureReply(HttpStatusCode.fromValue(httpStatus), ErrorType.SERVER)
    }

private const val MIN_ERROR_STATUS = 400
private const val MIN_SERVER_STATUS = 500
