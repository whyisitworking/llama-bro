package com.suhel.llamabro.hub.internal

import com.suhel.llamabro.hub.HfModel
import org.junit.Assert.assertEquals
import org.junit.Test
import java.io.File
import java.nio.file.Files

/** A record that doesn't read is a record that isn't there, whatever way it is wrong. */
internal class PlanStoreTest {
    private val model = HfModel("test/main:Q4_K_M")
    private val good =
        """{"version":1,"model":"test/main:Q4_K_M","commit":"c",""" +
            """"files":[{"path":"m.gguf","role":"Model","size":4,"oid":null}]}"""

    private fun layoutWith(vararg records: Pair<String, String>): CacheLayout {
        val layout = CacheLayout(Files.createTempDirectory("hub-planstore-").toFile())
        val dir = layout.recordsDir(PlanStore.INSTALLED).also { it.mkdirs() }
        for ((name, text) in records) File(dir, name).writeText(text)
        return layout
    }

    @Test fun aGoodRecordIsRead() {
        val layout = layoutWith("a.json" to good)
        assertEquals(1, PlanStore(layout, JvmStorage(), PlanStore.INSTALLED).readAll(model).size)
        assertEquals(1, PlanStore.readEvery(layout, PlanStore.INSTALLED).size)
    }

    @Test fun everyWayARecordCanBeWrongLeavesItOut() {
        val wrong =
            mapOf(
                "notJson" to "{",
                "array" to "[]",
                "primitive" to "7",
                "filesNotArray" to """{"version":1,"model":"test/main:Q4_K_M","commit":"c","files":"x"}""",
                "fileNotObject" to """{"version":1,"model":"test/main:Q4_K_M","commit":"c","files":["x"]}""",
                "unknownRole" to
                    """{"version":1,"model":"test/main:Q4_K_M","commit":"c",""" +
                    """"files":[{"path":"m","role":"Nope","size":1}]}""",
                "noPath" to
                    """{"version":1,"model":"test/main:Q4_K_M","commit":"c",""" +
                    """"files":[{"role":"Model","size":1}]}""",
                "pathNotPrimitive" to
                    """{"version":1,"model":"test/main:Q4_K_M","commit":"c",""" +
                    """"files":[{"path":[],"role":"Model","size":1}]}""",
                "sizeNotNumber" to
                    """{"version":1,"model":"test/main:Q4_K_M","commit":"c",""" +
                    """"files":[{"path":"m","role":"Model","size":"big"}]}""",
                "badModel" to """{"version":1,"model":"bad","commit":"c","files":[]}""",
                "modelNotPrimitive" to """{"version":1,"model":{},"commit":"c","files":[]}""",
            )
        for ((name, text) in wrong) {
            val layout = layoutWith("good.json" to good, "$name.json" to text)
            val store = PlanStore(layout, JvmStorage(), PlanStore.INSTALLED)
            assertEquals(name, 1, store.readAll(model).size)
            assertEquals(name, 1, PlanStore.readEvery(layout, PlanStore.INSTALLED).size)
        }
    }
}
