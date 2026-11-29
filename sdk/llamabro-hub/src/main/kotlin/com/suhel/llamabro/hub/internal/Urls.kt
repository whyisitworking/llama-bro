package com.suhel.llamabro.hub.internal

import java.net.URL

/** [endpoint] ending in exactly one slash, so a path appends to it. */
internal fun withTrailingSlash(endpoint: String): String = endpoint.trimEnd('/') + "/"

/** Whether [a] and [b] share scheme, host and port, the port taken as its scheme's default when none is written. */
internal fun sameOrigin(a: URL, b: URL): Boolean =
    a.protocol.equals(b.protocol, ignoreCase = true) &&
        a.host.equals(b.host, ignoreCase = true) &&
        effectivePort(a) == effectivePort(b)

private fun effectivePort(url: URL): Int = if (url.port >= 0) url.port else url.defaultPort
