package com.suhel.llamabro.demo.designsystem.samples

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * The design system covers every situation only if all of it can be seen (docs/design/design-system.md): each public
 * part is drawn by a sample that the gallery shows, and the gallery's groups are what the screenshots record
 * ([SampleGroupsTest]: light and dark, at normal and at large text).
 */
class GalleryCoverageTest {
    private val source = File("src/main/kotlin/com/suhel/llamabro/demo/designsystem")

    private fun kotlin(folder: String) =
        File(source, folder).walk().filter { it.extension == "kt" }.map { it.readText() }

    @Test fun everyPublicPartIsDrawnByTheGallery() {
        val parts = listOf("components", "patterns", "layout", "effects").flatMap(::kotlin).flatMap(::publicParts)
        assertTrue("the parts were found", parts.size > MANY)
        val drawn = drawnFrom("SampleGroups", kotlin("samples").joinToString("\n"))
        val missing = parts.filterNot { (shownAs[it] ?: it) in drawn }.toSet()
        assertEquals("add each to a sample, or say here why it can't be", emptySet<String>(), missing - notAlone)
        assertEquals("no longer missing, so no longer excused", emptySet<String>(), notAlone - missing)
    }

    @Test fun everySampleIsInTheGallery() {
        val code = kotlin("samples").joinToString("\n")
        val all = Regex("internal fun (\\w+Samples)\\(").findAll(code).map { it.groupValues[1] }.toSet()
        assertEquals(emptySet<String>(), all - drawnFrom("SampleGroups", code))
        assertEquals("one name each", SampleGroups.size, SampleGroups.map { it.golden }.toSet().size)
    }

    /** The finder itself: what is only named, and a name inside a longer one, isn't drawn. */
    @Test fun onlyWhatTheGalleryCallsIsDrawn() {
        val code =
            """
            val SampleGroups = listOf(SampleGroup("A") { SheetListSamples() })
            /** Not [Commented] or Commented(). */
            fun SheetListSamples() { Shown(); Text("Quoted()") } // Commented()
            fun ListSamples() { Unused() }
            private fun APreview() { Previewed() }
            """.trimIndent()
        val drawn = drawnFrom("SampleGroups", code)
        assertTrue("Shown" in drawn)
        val not = setOf("Commented", "Quoted", "ListSamples", "Unused", "Previewed", "APreview")
        assertEquals(emptySet<String>(), drawn intersect not)
    }

    /** The public composables that [code] declares, as their names. */
    private fun publicParts(code: String): List<String> =
        Regex("@Composable\\s+(?:@[^\\n]*\\n)*fun (?:<[^>]*> )?(?:\\w+\\.)?([A-Z]\\w*)\\(")
            .findAll(code)
            .map { it.groupValues[1] }
            .toList()

    /** Every name called from [root] in [code], through the functions and values that [code] itself declares. */
    private fun drawnFrom(root: String, code: String): Set<String> {
        val bare =
            code
                .replace(Regex("/\\*.*?\\*/", RegexOption.DOT_MATCHES_ALL), "")
                .replace(Regex("\"(?:\\\\.|[^\"\\\\])*\""), "\"\"")
                .replace(Regex("//[^\n]*"), "")
        // the file's own only: a value inside a sample is part of that sample
        val declaration = Regex("^(?:\\w+ )*(?:fun|val) (?:<[^>]*> )?(?:\\w+\\.)?(\\w+)", RegexOption.MULTILINE)
        val declared = declaration.findAll(bare).toList()
        val bodies =
            declared.mapIndexed { index, found ->
                val end = declared.getOrNull(index + 1)?.range?.first ?: bare.length
                found.groupValues[1] to bare.substring(found.range.last + 1, end)
            }
        val seen = mutableSetOf<String>()
        val left = ArrayDeque(listOf(root))
        while (left.isNotEmpty()) {
            val name = left.removeFirst()
            if (!seen.add(name)) continue
            for ((_, body) in bodies.filter { it.first == name }) {
                left += Regex("\\b(\\w+)\\b").findAll(body).map { it.groupValues[1] }.filterNot { it in seen }
            }
        }
        return seen
    }

    private companion object {
        const val MANY = 60

        /** A window can't be drawn in a sample: what is inside it is. */
        val shownAs =
            mapOf(
                "DemoDialog" to "DialogCard",
                "PhotoViewerDialog" to "PhotoViewer",
                "VoiceDialog" to "VoiceModeSample",
                "MenuSheet" to "MenuBody",
                "ChoiceSheet" to "ChoiceBody",
                "OptionsSheet" to "OptionsBody",
                "DetailsSheet" to "DetailsBody",
                "ReadingSheet" to "ReadingBody",
                // a model's card is the app's own page in a sheet's frame
                "ModelDetailsSheet" to "SheetFrame",
                // a switch is always its row's
                "DemoSwitch" to "SwitchRow",
            )

        /**
         * What only places, moves or puts glass behind other parts: the app's screenshots show the screens they make,
         * and Settings' Glass page the glass.
         */
        val notAlone =
            setOf(
                "AcrossGutter",
                "AppCanvas",
                "BottomBar",
                "Centered",
                "FadeThrough",
                "FloatingFrame",
                "GapAbove",
                "GlassPreview",
                "LazyStack",
                "ListHomeScreen",
                "MessageColumn",
                "OnGutter",
                "ReserveTallest",
                "Reveal",
                "ScrollStack",
                "Unfold",
                "WindowGlass",
            )
    }
}
