package com.suhel.llamabro.demo.server

import com.suhel.llamabro.server.KeyMatching
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

/**
 * The key clients send: the person's own, typed on the Server page and kept in the app's settings as typed (D249). No
 * key is made for them. A key an earlier version made (16 characters of Crockford base32, D173) is kept, and still
 * matched the way it was ([matchingFor]), so a computer using it keeps working.
 */
class ServerKey(private val settings: ServerSettings) {
    /** The key as stored; null while there is none. */
    val value: Flow<String?> = settings.key.map { stored -> stored?.takeIf { it.isNotBlank() } }

    /** The key to serve with; serving never starts without one. */
    suspend fun current(): String = checkNotNull(value.first()) { "no key" }

    /** Keeps [key] as the person typed it, less the spaces at its ends. */
    suspend fun set(key: String) {
        require(key.isNotBlank()) { "a key is not blank" }
        settings.setKey(key.trim())
    }

    companion object {
        /** Crockford's base32: the digits and the letters but I, L, O and U, which read as 1, 1, 0 and V. */
        private const val ALPHABET = "0123456789ABCDEFGHJKMNPQRSTVWXYZ"
        private const val LENGTH = 16
        private const val GROUP = 4

        /** Whether [key] is one an earlier version made (D173). */
        fun isMade(key: String): Boolean = key.length == LENGTH && key.all { it in ALPHABET }

        /**
         * How the server matches [key]: a made key as it always was, case, spaces and dashes aside (D173), since its
         * computers may hold it in groups; the person's own byte for byte, as upstream does (D249).
         */
        fun matchingFor(key: String): KeyMatching = if (isMade(key)) KeyMatching.Typable else KeyMatching.Exact

        /** [key] as a person reads it: a made one in four groups (`K7QM-4RTX-9HCD-2WNB`), their own as they typed it. */
        fun shown(key: String): String = if (isMade(key)) key.chunked(GROUP).joinToString("-") else key
    }
}
