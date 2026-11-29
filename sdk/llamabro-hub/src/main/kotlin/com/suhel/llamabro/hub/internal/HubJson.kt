package com.suhel.llamabro.hub.internal

import com.suhel.llamabro.hub.HubException
import com.suhel.llamabro.hub.spi.Response
import com.suhel.llamabro.hub.spi.Transport
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.longOrNull

/** The string at [key], or null when it is missing or not a JSON string (a number is not read as one). */
internal fun JsonObject.stringOrNull(key: String): String? =
    (this[key] as? JsonPrimitive)?.takeIf { it.isString }?.content

/** The number at [key], or 0 when it is missing or not a number. */
internal fun JsonObject.longOrZero(key: String): Long = (this[key] as? JsonPrimitive)?.longOrNull ?: 0L

/** The strings of the `tags` array; anything else in it is left out. */
internal fun JsonObject.tags(): List<String> =
    (this["tags"] as? JsonArray).orEmpty().mapNotNull { tag ->
        (tag as? JsonPrimitive)?.takeIf { it.isString }?.content
    }

/** One JSON answer and its headers. */
internal class JsonAnswer(val json: JsonElement, val headers: Map<String, List<String>>)

/**
 * A GET answered with JSON, for search and model metadata, worded by [what] it asked for. A refusal or an error status
 * is thrown as [requestFailure] says. [Resolver] words its failures for the repo's gating and the Hub's own error text,
 * and reads no headers, so it keeps its own.
 */
internal suspend fun getJson(transport: Transport, url: String, what: String): JsonAnswer =
    withContext(Dispatchers.IO) {
        transport.open("GET", url, mapOf("Accept" to "application/json")).use { response ->
            val body =
                response.body
                    ?.bufferedReader()
                    ?.use { it.readText() }
                    .orEmpty()
            if (response.status != HttpStatus.OK) throw requestFailure(response, what)
            try {
                JsonAnswer(Json.parseToJsonElement(body), response.headers)
            } catch (e: SerializationException) {
                throw HubException.Network("invalid Hub JSON for $what", e, true)
            }
        }
    }

/** A 200 answer that is not the shape [what] needs. */
internal fun invalidAnswer(what: String) = HubException.Network("invalid Hub $what response", null, true)

/** What a non-200 answer to a request for [what] means. */
internal fun requestFailure(response: Response, what: String): HubException =
    hubFailure(response, "$what needs a token with access", "$what not found", "$what: HTTP ${response.status}")
