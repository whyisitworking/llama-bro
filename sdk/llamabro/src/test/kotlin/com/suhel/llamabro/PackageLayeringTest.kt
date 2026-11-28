package com.suhel.llamabro

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** The package roles of D204: `chat` imports neither `conversation` nor `audio`, and `spi` nothing internal. */
class PackageLayeringTest {
    private val root = File("src/main/kotlin/com/suhel/llamabro")

    private fun violations(dir: String, forbidden: List<String>): List<String> {
        val files = File(root, dir).listFiles { f -> f.extension == "kt" }.orEmpty()
        assertTrue("no sources found in $dir", files.isNotEmpty())
        return files.flatMap { f ->
            f
                .readLines()
                .filter { line -> forbidden.any { line.startsWith("import com.suhel.llamabro.$it.") } }
                .map { "${f.name}: $it" }
        }
    }

    @Test
    fun chatImportsNeitherConversationNorAudio() {
        assertEquals(emptyList<String>(), violations("chat", listOf("conversation", "audio")))
    }

    @Test
    fun spiImportsNothingInternal() {
        assertEquals(emptyList<String>(), violations("spi", listOf("internal")))
    }
}
