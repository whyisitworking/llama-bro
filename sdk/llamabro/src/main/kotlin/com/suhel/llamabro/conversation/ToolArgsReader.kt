package com.suhel.llamabro.conversation

import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/**
 * Reads a tool call's arguments the way llama.cpp's harness does: a lenient parse for JSON that was cut short, and a
 * read of one string field without parsing the rest, since write and edit tools carry whole files. Port of llama.cpp
 * b13151 ui/lib/harness/src/trace/args.ts and `stringArg` in `phrasing.ts`, checked through [ToolActivities] by
 * CompactionGoldenTest. JavaScript's `JSON.parse` and patterns decide what counts as JSON and as white space there,
 * so this follows them where kotlinx and Kotlin differ.
 */
internal object ToolArgsReader {
    /** What JavaScript's `\s` and `trim` count as white space; Kotlin's own sets differ (U+FEFF, U+001C to U+001F). */
    fun isJsSpace(c: Char): Boolean =
        c == ' ' || c in '\t'..'\r' || c == '\u00A0' || c == '\u1680' || c in '\u2000'..'\u200A' ||
            c == '\u2028' || c == '\u2029' || c == '\u202F' || c == '\u205F' || c == '\u3000' || c == '\uFEFF'

    /** JavaScript's line terminators, which `.` in a pattern does not match. */
    private fun isJsLineEnd(c: Char): Boolean = c == '\n' || c == '\r' || c == '\u2028' || c == '\u2029'

    /** `stringArg`: a string argument that is not blank, as written. */
    fun stringArg(args: JsonObject?, key: String): String? =
        (args?.get(key) as? JsonPrimitive)?.takeIf { it.isString }?.content?.takeIf { s -> s.any { !isJsSpace(it) } }

    private val jsonNumber = Regex("-?(0|[1-9][0-9]*)(\\.[0-9]+)?([eE][+-]?[0-9]+)?")

    /** Whether [e] holds only what `JSON.parse` reads: kotlinx also takes bare words where a value goes. */
    private fun isStrict(e: JsonElement): Boolean =
        when (e) {
            is JsonNull -> true

            is JsonPrimitive ->
                e.isString || e.content == "true" || e.content == "false" ||
                    jsonNumber.matches(e.content)

            is JsonArray -> e.all(::isStrict)

            is JsonObject -> e.values.all(::isStrict)
        }

    /** A control character written raw inside a string, which `JSON.parse` refuses and kotlinx reads. */
    private fun hasRawControlInString(text: String): Boolean {
        var inString = false
        var escape = false
        for (c in text) {
            when {
                escape -> escape = false
                c == '\\' && inString -> escape = true
                c == '"' -> inString = !inString
                inString && c < ' ' -> return true
            }
        }
        return false
    }

    /** `JSON.parse`: the value, or null when the text is not JSON (the text `null` reads as [JsonNull]). */
    private fun parseStrict(text: String): JsonElement? {
        if (hasRawControlInString(text)) return null
        val parsed =
            try {
                Json.parseToJsonElement(text)
            } catch (_: SerializationException) {
                return null
            }
        return parsed.takeIf(::isStrict)
    }

    /** What a scan of cut-short JSON found still open at its end. */
    private class Open(val inString: Boolean, val escape: Boolean, val containers: List<Char>)

    /** `scanPartialJson`'s walk: what is open at the end of [args], or null when a container closes another's. */
    private fun scan(args: String): Open? {
        var inString = false
        var escape = false
        val containers = ArrayDeque<Char>()
        for (c in args) {
            when {
                escape -> escape = false
                c == '\\' && inString -> escape = true
                c == '"' -> inString = !inString
                inString -> Unit
                c == '{' || c == '[' -> containers.addLast(c)
                c == '}' && containers.removeLastOrNull() != '{' -> return null
                c == ']' && containers.removeLastOrNull() != '[' -> return null
            }
        }
        return Open(inString, escape, containers)
    }

    /** [args] with what [open] names closed: the string, then each container, innermost first. */
    private fun closed(args: String, open: Open): String =
        buildString {
            append(args)
            // a dangling escape: keep the backslash as a literal so the string can close
            if (open.escape) append('\\')
            if (open.inString) {
                append('"')
            } else {
                // `completed.replace(/,?\s*$/, "")`
                while (isNotEmpty() && isJsSpace(last())) setLength(length - 1)
                if (endsWith(',')) setLength(length - 1)
            }
            for (c in open.containers.asReversed()) append(if (c == '{') '}' else ']')
        }

    /**
     * `parsePartialJsonArgs`: arguments that may be cut short, with the open string and containers closed so the keys
     * received so far can be read. Null when the arguments are not an object.
     */
    fun parsePartial(args: String): JsonObject? {
        parseStrict(args)?.let { return it as? JsonObject }
        return scan(args)?.let { parseStrict(closed(args, it)) as? JsonObject }
    }

    private fun skipSpace(args: String, from: Int): Int {
        var i = from
        while (i < args.length && isJsSpace(args[i])) i++
        return i
    }

    /** Where the string that starts at [start] ends: the index of its closing quote, or -1 when it has none. */
    private fun stringEnd(args: String, start: Int): Int {
        var i = start
        while (i < args.length && args[i] != '"') {
            i +=
                when {
                    args[i] != '\\' -> 1
                    i + 1 < args.length && !isJsLineEnd(args[i + 1]) -> 2
                    else -> return -1
                }
        }
        return if (i < args.length) i else -1
    }

    /** The string that `\s*:\s*"((?:[^"\\]|\\.)*)"` matches at [from], still escaped; null when it does not match. */
    private fun valueAt(args: String, from: Int): String? {
        val colon = skipSpace(args, from)
        if (args.getOrNull(colon) != ':') return null
        val quote = skipSpace(args, colon + 1)
        if (args.getOrNull(quote) != '"') return null
        val end = stringEnd(args, quote + 1)
        return if (end < 0) null else args.substring(quote + 1, end)
    }

    /** The first place `"key"\s*:\s*"((?:[^"\\]|\\.)*)"` matches in [args]: what its string holds, still escaped. */
    private fun fieldLiteral(args: String, key: String): String? {
        val quoted = "\"$key\""
        var at = args.indexOf(quoted)
        while (at >= 0) {
            valueAt(args, at + quoted.length)?.let { return it }
            at = args.indexOf(quoted, at + 1)
        }
        return null
    }

    /**
     * `extractToolArgString`: one string field read out of the arguments without parsing them all. The first of
     * [keys] that holds a string wins.
     */
    fun extractString(args: String, keys: List<String>): String? =
        keys.firstNotNullOfOrNull { key ->
            fieldLiteral(args, key)?.let { (parseStrict("\"$it\"") as? JsonPrimitive)?.content }
        }
}
