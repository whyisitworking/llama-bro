package com.suhel.llamabro.demo.text

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.w3c.dom.Element
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory

/**
 * Every language the demo speaks (D264) says everything the English does, with the same arguments: a missing string
 * would show English in the middle of another language, and a wrong argument crashes the screen that formats it. Read
 * from the app's and the design system's resource folders, so a string added in English alone fails here.
 */
class TranslationsTest {
    private val modules = listOf(File("src/main/res"), File("../designsystem/src/main/res"))

    @Test fun theLanguagesAreTheOnesDecided() {
        modules.forEach { res ->
            assertEquals("${res.path}: language folders", LANGUAGES, languagesOf(res))
        }
    }

    @Test fun everyLanguageHasEveryStringWithTheSameArguments() {
        val problems =
            modules.flatMap { res ->
                val english = entriesOf(File(res, "values"))
                languagesOf(res).flatMap { folder ->
                    val translated = entriesOf(File(res, folder))
                    val missing = (english.keys - translated.keys).map { "$folder: $it is missing" }
                    val extra = (translated.keys - english.keys).map { "$folder: $it isn't in English" }
                    val arguments =
                        english.keys.intersect(translated.keys).mapNotNull { key ->
                            val want = english.getValue(key).flatMap(::argumentsOf).toSet()
                            val got = translated.getValue(key).map(::argumentsOf)
                            got
                                .firstOrNull { it.toSet() != want && !(key.isPlural && it.toSet().isSubsetOf(want)) }
                                ?.let { "$folder: $key has arguments $it, English has $want" }
                        }
                    missing + extra + arguments
                }
            }
        assertTrue(problems.joinToString("\n"), problems.isEmpty())
    }

    @Test fun everyPluralHasItsOtherForm() {
        val problems =
            modules.flatMap { res ->
                (listOf("values") + languagesOf(res)).flatMap { folder ->
                    pluralsOf(File(res, folder))
                        .filterValues { "other" !in it }
                        .keys
                        .map { "$folder: plural $it has no 'other'" }
                }
            }
        assertTrue(problems.joinToString("\n"), problems.isEmpty())
    }

    /** A string's text, or a plural's items' texts, by name; strings marked `translatable="false"` are left out. */
    private fun entriesOf(folder: File): Map<Key, List<String>> {
        val strings =
            elements(folder, "string")
                .filter { it.getAttribute("translatable") != "false" }
                .associate { Key(it.getAttribute("name"), isPlural = false) to listOf(it.textContent) }
        val plurals =
            pluralsOf(folder).map { (name, items) -> Key(name, isPlural = true) to items.values.toList() }.toMap()
        return strings + plurals
    }

    private fun pluralsOf(folder: File): Map<String, Map<String, String>> =
        elements(folder, "plurals").associate { plural ->
            val items = plural.getElementsByTagName("item")
            plural.getAttribute("name") to
                (0 until items.length)
                    .map { items.item(it) as Element }
                    .associate { it.getAttribute("quantity") to it.textContent }
        }

    private fun elements(folder: File, tag: String): List<Element> =
        folder
            .listFiles { f -> f.extension == "xml" }
            .orEmpty()
            .flatMap { file ->
                val nodes =
                    DocumentBuilderFactory
                        .newInstance()
                        .newDocumentBuilder()
                        .parse(
                            file,
                        ).getElementsByTagName(tag)
                (0 until nodes.length).map { nodes.item(it) as Element }
            }

    private fun languagesOf(res: File): Set<String> =
        res
            .listFiles { f -> f.isDirectory && f.name.startsWith("values-") && f.name !in NOT_LANGUAGES }
            .orEmpty()
            .filter { folder ->
                folder.listFiles { f -> f.extension == "xml" }.orEmpty().any {
                    "<string" in
                        it.readText()
                }
            }.map { it.name }
            .toSet()

    /** A string's format arguments, as written: `%1$s`, `%2$d`, `%1$.1f`. */
    private fun argumentsOf(text: String): List<String> = ARGUMENT.findAll(text).map { it.value }.toList()

    private fun Set<String>.isSubsetOf(other: Set<String>) = other.containsAll(this)

    /** A plural's forms may leave its count out ("one file" for "%d files"); a string may not. */
    private data class Key(val name: String, val isPlural: Boolean) {
        override fun toString() = name
    }

    private companion object {
        val LANGUAGES =
            setOf(
                "values-hi",
                // Indonesian: Android's resource folders still name it by its old code
                "values-in",
                // Brazilian Portuguese and Latin American Spanish, for every Portuguese and Spanish phone (D264)
                "values-pt",
                "values-es",
                "values-de",
                "values-fr",
                "values-ja",
                "values-ko",
            )
        val NOT_LANGUAGES = setOf("values-night", "values-v31", "values-v34")
        val ARGUMENT = Regex("""%(\d+\$)?[-#+ 0,(]*\d*(\.\d+)?[sdfxXc]""")
    }
}
