package com.suhel.llamabro.server

import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.server.application.ApplicationCall
import io.ktor.server.application.createApplicationPlugin
import io.ktor.server.request.path
import io.ktor.server.response.header
import java.security.MessageDigest

/** The paths that need no key, as upstream's `--api-key` leaves them: only the two health probes (D214). */
private val openPaths = setOf("/health", "/v1/health")

private const val BEARER = "Bearer "
private const val MILLIS_PER_SECOND = 1_000L

/**
 * The one key a request presents, as upstream reads it (D215): `Authorization`, and `x-api-key` only when that is
 * empty or absent, with a leading `Bearer ` taken off whichever was read, if it is there. A bare key works. Null when
 * neither header has anything.
 */
private fun presented(authorization: String?, xApiKey: String?): String? =
    (authorization?.takeIf { it.isNotEmpty() } ?: xApiKey?.takeIf { it.isNotEmpty() })?.removePrefix(BEARER)

/** Whether a request carries [key], as [matching] compares them; the headers decide as [presented] says. */
internal fun carriesKey(
    key: String,
    authorization: String?,
    xApiKey: String?,
    matching: KeyMatching = KeyMatching.Exact,
): Boolean {
    val presented = presented(authorization, xApiKey) ?: return false
    return MessageDigest.isEqual(matching.normalise(presented).toByteArray(), matching.normalise(key).toByteArray())
}

internal class AuthConfig {
    var apiKey: String? = null
    var keyMatching: KeyMatching = KeyMatching.Exact

    /** The running server's throttle, shared with any other route that counts failures; null when it is off. */
    var wrongKeys: WrongKeys? = null

    /** Whether the pairing routes are served: they need no key, and judge their own requests. */
    var pairing: Boolean = false
    var onRejected: (client: String, path: String, status: Int, reason: String) -> Unit = { _, _, _, _ -> }
}

/** The 429 a throttled address gets, with `Retry-After` in whole seconds, for [wait] milliseconds more. */
internal suspend fun ApplicationCall.respondThrottled(
    wait: Long,
    onRejected: (client: String, path: String, status: Int, reason: String) -> Unit,
) {
    val seconds = (wait + MILLIS_PER_SECOND - 1) / MILLIS_PER_SECOND
    val status = HttpStatusCode.TooManyRequests
    response.header(HttpHeaders.RetryAfter, seconds.toString())
    onRejected(request.local.remoteAddress, request.path(), status.value, "too many wrong API keys")
    respondError(status, "Too many wrong API keys; try again in $seconds s", ErrorType.RATE_LIMIT)
}

internal val ApiKeyAuth =
    createApplicationPlugin("LlamaBroApiKey", ::AuthConfig) {
        val key = pluginConfig.apiKey
        val matching = pluginConfig.keyMatching
        val wrongKeys = pluginConfig.wrongKeys
        val onRejected = pluginConfig.onRejected
        val pairing = pluginConfig.pairing

        onCall { call ->
            if (key == null) return@onCall
            if (call.request.path() in openPaths) return@onCall
            if (pairing && isPairingPath(call.request.path())) return@onCall
            val authorization = call.request.headers[HttpHeaders.Authorization]
            val xApiKey = call.request.headers["x-api-key"]
            // the key is judged first, in constant time, and the throttle then decides and records in one step, so
            // parallel guesses can't all pass its check; a throttled address gets 429 whatever the answer, so no
            // answer tells a right guess apart
            val ok = carriesKey(key, authorization, xApiKey, matching)
            val guessed = !ok && presented(authorization, xApiKey) != null
            val wait = wrongKeys?.check(call.request.local.remoteAddress, ok, guessed)
            when {
                wait != null -> call.respondThrottled(wait, onRejected)

                !ok -> {
                    val status = HttpStatusCode.Unauthorized
                    onRejected(
                        call.request.local.remoteAddress,
                        call.request.path(),
                        status.value,
                        "invalid or missing API key",
                    )
                    call.respondError(status, "Invalid API Key", ErrorType.AUTHENTICATION)
                }
            }
        }
    }
