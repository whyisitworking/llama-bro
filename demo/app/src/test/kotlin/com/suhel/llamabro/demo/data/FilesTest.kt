package com.suhel.llamabro.demo.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.IOException

/** A write that fails partway leaves no file behind. */
class FilesTest {
    @get:Rule val folder = TemporaryFolder()

    @Test fun aWriteThatFailsPartwayLeavesNoFile() {
        val file = folder.root.resolve("p.jpg")
        try {
            file.writeWholeOrNothing {
                it.writeText("half a picture")
                throw IOException("the disk is full")
            }
            fail("the failure goes on")
        } catch (expected: IOException) {
        }
        assertFalse(file.exists())
    }

    @Test fun aWholeWriteIsKept() {
        val file = folder.root.resolve("p.jpg")
        file.writeWholeOrNothing { it.writeText("a picture") }
        assertEquals("a picture", file.readText())
    }
}
