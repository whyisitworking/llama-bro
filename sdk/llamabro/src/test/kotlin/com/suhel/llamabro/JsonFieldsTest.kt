package com.suhel.llamabro

import com.suhel.llamabro.internal.intOrNull
import com.suhel.llamabro.internal.stringOrNull
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class JsonFieldsTest {
    private val o = Json.parseToJsonElement("""{"s":"x","n":7,"z":null,"o":{"a":1}}""") as JsonObject

    @Test
    fun aStringIsRead() = assertEquals("x", o.stringOrNull("s"))

    @Test
    fun aNumberIsNotText() = assertNull(o.stringOrNull("n"))

    @Test
    fun nullAbsentAndObjectAreNotText() {
        assertNull(o.stringOrNull("z"))
        assertNull(o.stringOrNull("missing"))
        assertNull(o.stringOrNull("o"))
    }

    @Test
    fun aNumberIsAnInt() = assertEquals(7, o.intOrNull("n"))

    @Test
    fun aStringOfDigitsIsAnInt() =
        assertEquals(42, (Json.parseToJsonElement("""{"n":"42"}""") as JsonObject).intOrNull("n"))

    @Test
    fun nullAbsentObjectAndTextAreNotAnInt() {
        assertNull(o.intOrNull("z"))
        assertNull(o.intOrNull("missing"))
        assertNull(o.intOrNull("o"))
        assertNull(o.intOrNull("s"))
    }
}
