package com.suhel.llamabro.demo.text

import com.suhel.llamabro.demo.R
import java.io.File
import java.util.Locale
import javax.xml.parsers.DocumentBuilderFactory

/**
 * A [UiText] as the English build shows it, read from the app's own `res/values` files with no Android underneath, so a
 * plain JVM test can still say what the person reads (D264). Formats as `Resources.getString` does for English.
 */
val UiText.english: String
    get() =
        when (this) {
            is UiText.Raw -> value
            is UiText.Dotted -> parts.map { it.english }.filter(String::isNotBlank).joinToString(DOT)
            is UiText.Res -> EnglishStrings.format(EnglishStrings.string(id), args)
            is UiText.Plural -> EnglishStrings.format(EnglishStrings.plural(id, count), args)
        }

/** [english], for a line that may be absent. */
val UiText?.englishOrNull: String? get() = this?.english

/** The app's English strings and plurals, by resource name, and the generated ids that name them. */
object EnglishStrings {
    private val values = File("src/main/res/values")

    private val documents by lazy {
        check(values.isDirectory) { "res/values not found at ${values.absolutePath}" }
        values
            .listFiles { f -> f.extension == "xml" }
            .orEmpty()
            .map { DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(it) }
    }

    /** Every `<string>` by name, as written in the file (escapes not yet undone). */
    val strings: Map<String, String> by lazy {
        documents
            .flatMap { doc ->
                val nodes = doc.getElementsByTagName("string")
                (0 until nodes.length).map { nodes.item(it) }
            }.associate { it.attributes.getNamedItem("name").nodeValue to it.textContent }
    }

    /** Every `<plurals>` by name: its quantities and their text. */
    val plurals: Map<String, Map<String, String>> by lazy {
        documents
            .flatMap { doc ->
                val nodes = doc.getElementsByTagName("plurals")
                (0 until nodes.length).map { nodes.item(it) }
            }.associate { node ->
                val items = node.childNodes
                node.attributes.getNamedItem("name").nodeValue to
                    (0 until items.length)
                        .map { items.item(it) }
                        .filter { it.nodeName == "item" }
                        .associate { it.attributes.getNamedItem("quantity").nodeValue to it.textContent }
            }
    }

    private val stringNames by lazy { names(R.string::class.java) }
    private val pluralNames by lazy { names(R.plurals::class.java) }

    fun string(id: Int): String = unescape(strings.getValue(stringNames.getValue(id)))

    fun plural(id: Int, count: Int): String {
        val items = plurals.getValue(pluralNames.getValue(id))
        return unescape(items[if (count == 1) "one" else "other"] ?: items.getValue("other"))
    }

    fun format(pattern: String, args: List<Any>): String =
        if (args.isEmpty()) {
            pattern
        } else {
            String.format(Locale.ENGLISH, pattern, *args.map { if (it is UiText) it.english else it }.toTypedArray())
        }

    private fun names(type: Class<*>): Map<Int, String> = type.fields.associate { it.getInt(null) to it.name }

    /** What aapt does to a string's text: its escapes undone, its surrounding quotes dropped. */
    fun unescape(text: String): String {
        val out = StringBuilder()
        var i = 0
        val raw = text.trim().removeSurrounding("\"")
        while (i < raw.length) {
            val c = raw[i]
            if (c == '\\' && i + 1 < raw.length) {
                val next = raw[i + 1]
                when (next) {
                    'n' -> {
                        out.append('\n')
                    }

                    't' -> {
                        out.append('\t')
                    }

                    'u' -> {
                        out.append(raw.substring(i + 2, i + UNICODE_END).toInt(HEX).toChar())
                        i += UNICODE_END - 2
                    }

                    else -> {
                        out.append(next)
                    }
                }
                i += 2
            } else {
                out.append(c)
                i++
            }
        }
        return out.toString()
    }

    private const val UNICODE_END = 6
    private const val HEX = 16
}
