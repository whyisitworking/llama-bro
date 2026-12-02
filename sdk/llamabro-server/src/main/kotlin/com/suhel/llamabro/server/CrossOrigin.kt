package com.suhel.llamabro.server

import io.ktor.http.HttpHeaders
import io.ktor.server.application.ApplicationCall
import io.ktor.server.request.httpMethod

private const val SCHEME_SEPARATOR = "://"
private const val MAPPED_IPV4 = "::ffff:"
private const val MAX_OCTET = 255
private val IPV4_LOOPBACK = Regex("""127\.(\d+)\.(\d+)\.(\d+)""")

// only these characters: the text can never be a name, so parsing it as an address cannot look anything up
private val IPV6_LITERAL = Regex("""[0-9a-fA-F:.]+(%[0-9a-zA-Z._~-]+)?""")

/** Upstream's `ascii_lower`: `lowercase()` also folds non-ASCII letters, and a header's bytes are not text. */
private fun asciiLower(text: String): String =
    String(CharArray(text.length) { text[it].let { c -> if (c in 'A'..'Z') c + ('a' - 'A') else c } })

/** A dotted IPv4 address in 127.0.0.0/8, each octet at most 255 (upstream's `ipv4_is_loopback`). */
private fun ipv4IsLoopback(text: String): Boolean =
    IPV4_LOOPBACK
        .matchEntire(text)
        ?.groupValues
        ?.drop(1)
        ?.all { (it.toIntOrNull() ?: Int.MAX_VALUE) <= MAX_OCTET }
        ?: false

/**
 * Whether [text] is an IPv6 loopback literal in any form (`::1`, `0:0:0:0:0:0:0:1`, a `%scope` after it), parsed
 * without a name lookup: [IPV6_LITERAL] admits only hex digits, colons and dots, and `InetAddress` takes a string with
 * a colon in it as a literal.
 */
private fun ipv6IsLoopback(text: String): Boolean =
    ':' in text && IPV6_LITERAL.matches(text) &&
        runCatching {
            java.net.InetAddress
                .getByName(text.substringBefore('%'))
                .isLoopbackAddress
        }.getOrDefault(false)

/** 127.0.0.0/8, any IPv6 loopback literal, or an IPv4-mapped 127.0.0.0/8 (upstream's `addr_is_loopback`, widened). */
internal fun isLoopbackAddress(address: String): Boolean {
    val text = asciiLower(address)
    return if (text.startsWith(MAPPED_IPV4)) {
        ipv4IsLoopback(text.removePrefix(MAPPED_IPV4))
    } else {
        ipv4IsLoopback(text) || ipv6IsLoopback(text)
    }
}

/** The name in a `Host` value, lowercase, without its port or an IPv6 address's brackets (upstream's `host_name`). */
private fun hostName(host: String): String =
    if (host.startsWith("[")) {
        host.indexOf(']').let { if (it < 0) "" else asciiLower(host.substring(1, it)) }
    } else {
        asciiLower(host.substringBefore(':'))
    }

// the unspecified addresses only reach this machine, e.g. curl http://0.0.0.0:8080 (upstream's comment)
private fun namesThisMachine(name: String): Boolean =
    name in setOf("localhost", "0.0.0.0", "::") || isLoopbackAddress(name)

/**
 * Whether [Cors.None] lets this real request in, as upstream's `request_origin_is_allowed` does for `--cors localhost`
 * (server-http.cpp, D215). A server reached on a loopback [localAddress] answers only a `Host` naming loopback (the
 * DNS rebinding guard). With an `Origin` it must be the request's own `Host`. Without one a request passes, unless the
 * browser says it came from another site, and then only a GET navigation to the frontend path ([frontendPath]) does.
 */
@Suppress("LongParameterList") // the request's own values, one each, so tests call the guard without a server
internal fun originAllowed(
    localAddress: String,
    host: String?,
    origin: String?,
    fetchSite: String?,
    fetchMode: String?,
    method: String,
    frontendPath: Boolean,
): Boolean {
    val hostValue = host.orEmpty()
    if (isLoopbackAddress(localAddress) && !namesThisMachine(hostName(hostValue))) return false
    if (!origin.isNullOrEmpty()) {
        val separator = origin.indexOf(SCHEME_SEPARATOR)
        return hostValue.isNotEmpty() &&
            separator >= 0 &&
            asciiLower(origin.substring(separator + SCHEME_SEPARATOR.length)) == asciiLower(hostValue)
    }
    if (fetchSite in setOf("cross-site", "same-site")) {
        return frontendPath && method == "GET" && fetchMode == "navigate"
    }
    return true
}

internal fun ApplicationCall.sameOriginOnly(frontendPath: Boolean): Boolean =
    originAllowed(
        localAddress = request.local.localAddress,
        host = request.headers[HttpHeaders.Host],
        origin = request.headers[HttpHeaders.Origin],
        fetchSite = request.headers["Sec-Fetch-Site"],
        fetchMode = request.headers["Sec-Fetch-Mode"],
        method = request.httpMethod.value,
        frontendPath = frontendPath,
    )
