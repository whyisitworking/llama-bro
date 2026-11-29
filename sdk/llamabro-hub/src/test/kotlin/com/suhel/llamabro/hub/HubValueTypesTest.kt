package com.suhel.llamabro.hub

import com.suhel.llamabro.hub.SearchFixtures.ScriptedTransport
import com.suhel.llamabro.hub.SearchFixtures.hub
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test

/** The hub's results are values: what a call returns twice compares equal (D206). */
internal class HubValueTypesTest {
    private fun scripted(): ScriptedTransport =
        ScriptedTransport().also { it.model("ggml-org/Value-GGUF", "Value-Q4_K_M.gguf", base = null) }

    @Test fun twoFilesResultsOfOneRepoAreEqual() =
        runBlocking {
            val client = hub(scripted())

            val first = client.files("ggml-org/Value-GGUF")
            val second = client.files("ggml-org/Value-GGUF")

            assertEquals(first, second)
            assertEquals(first.hashCode(), second.hashCode())
        }

    @Test fun twoPlansOfOneRepoAreEqualAndAnotherCommitIsNot() =
        runBlocking {
            val client = hub(scripted())
            val model = HfModel("ggml-org/Value-GGUF")

            val first = client.plan(model)
            val second = client.plan(model)

            assertEquals(first, second)
            assertEquals(first.hashCode(), second.hashCode())
            assertNotEquals(first, first.copy(commit = "b".repeat(40)))
        }

    @Test fun theSameFileOfAnotherRepoIsAnotherFile() {
        val file = HubFile("a.gguf", HubFile.Role.Model, 1, null, false, sourceRepo = "a/one", sourceCommit = "c")

        assertEquals(file, file.copy())
        assertNotEquals(file, file.copy(sourceRepo = "a/two"))
    }

    @Test fun aCursorIsAValue() {
        assertEquals(SearchCursor("x"), SearchCursor("x"))
        assertEquals(SearchCursor("x").hashCode(), SearchCursor("x").hashCode())
    }
}
