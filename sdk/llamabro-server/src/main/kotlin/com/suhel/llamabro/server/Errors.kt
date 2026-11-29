package com.suhel.llamabro.server

import io.ktor.http.ContentType
import io.ktor.http.HttpStatusCode
import io.ktor.server.application.ApplicationCall
import io.ktor.server.response.respondText
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/** The error body OpenAI's clients parse (llama-server answers with it too): `{"error":{"code","message","type"}}`. */
internal fun errorBody(
    status: HttpStatusCode,
    message: String,
    type: String,
    extra: Map<String, Int> = emptyMap(),
): String =
    buildJsonObject {
        put(
            "error",
            buildJsonObject {
                put("code", status.value)
                put("message", message)
                put("type", type)
                extra.forEach { (name, value) -> put(name, value) }
            },
        )
    }.toString()

/** Answers with [errorBody]; [extra] is a type's own fields, as llama-server adds `n_prompt_tokens` and `n_ctx`. */
internal suspend fun ApplicationCall.respondError(
    status: HttpStatusCode,
    message: String,
    type: String,
    extra: Map<String, Int> = emptyMap(),
) = respondText(errorBody(status, message, type, extra), ContentType.Application.Json, status)

/** llama-server's names for the error types. */
internal object ErrorType {
    const val AUTHENTICATION = "authentication_error"
    const val INVALID_REQUEST = "invalid_request_error"
    const val EXCEED_CONTEXT_SIZE = "exceed_context_size_error"
    const val NOT_SUPPORTED = "not_supported_error"
    const val NOT_FOUND = "not_found_error"

    /** llama-server's; also Anthropic's name, used for a pairing asked from another site (D174). */
    const val PERMISSION = "permission_error"

    /** Not llama-server's, which has no throttle (D173): Anthropic's name, which OpenAI's clients also read as 429. */
    const val RATE_LIMIT = "rate_limit_error"
    const val SERVER = "server_error"
    const val UNAVAILABLE = "unavailable_error"
}
