package com.suhel.llamabro.demo.designsystem.samples

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * The design system covers every situation only if all of it can be seen (docs/design/design-system.md): each public
 * part is in a sample, each sample is in the gallery, and each of the gallery's groups has its six screenshots' names.
 */
class GalleryCoverageTest {
    private val source = File("src/main/kotlin/com/suhel/llamabro/demo/designsystem")
    private val samples = kotlin("samples").joinToString("\n") { it.readText().withoutImports() }

    private fun kotlin(folder: String) = File(source, folder).walk().filter { it.extension == "kt" }

    private fun String.withoutImports() = lines().filterNot { it.startsWith("import ") }.joinToString("\n")

    @Test fun everyPublicPartIsInASample() {
        val part = Regex("@Composable\\n(?:@[^\\n]*\\n)*fun (?:<[^>]*> )?(?:\\w+\\.)?([A-Z]\\w*)\\(")
        val parts =
            listOf("components", "patterns", "layout")
                .flatMap(::kotlin)
                .flatMap { file -> part.findAll(file.readText()).map { it.groupValues[1] } }
        assertTrue("the parts were found", parts.size > MANY)
        val missing =
            parts.filterNot { name -> Regex("\\b${shownAs[name] ?: name}\\s*[({]").containsMatchIn(samples) }
        assertEquals("add each to a sample, or say here why it can't be", emptyList<String>(), missing - notAlone)
        assertEquals("no longer missing, so no longer excused", emptySet<String>(), notAlone - missing.toSet())
    }

    @Test fun everySampleIsInTheGallery() {
        val groups = File(source, "samples/SampleGroups.kt").readText()
        val all =
            Regex("internal fun (\\w+Samples)\\(\\)").findAll(samples).map { it.groupValues[1] }.toSet() -
                partsOfASample
        assertEquals(emptyList<String>(), all.filterNot { "$it()" in groups })
        assertEquals("one name each", SampleGroups.size, SampleGroups.map { it.golden }.toSet().size)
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

        /** Samples that another one is made of. */
        val partsOfASample = setOf("MicSamples", "HeldSamples")

        /** What only places other parts and draws nothing: the app's screenshots show the screens they make. */
        val notAlone =
            setOf(
                "AcrossGutter",
                "AppCanvas",
                "BottomBar",
                "Centered",
                "FloatingFrame",
                "GapAbove",
                "LazyStack",
                "ListHomeScreen",
                "MessageColumn",
                "OnGutter",
                "ReserveTallest",
                "ScrollStack",
            )
    }
}
