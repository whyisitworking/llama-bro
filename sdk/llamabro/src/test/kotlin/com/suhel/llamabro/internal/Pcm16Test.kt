package com.suhel.llamabro.internal

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Test

/** [Pcm16] is upstream's little-endian 16-bit PCM, the one codec every audio path uses. */
class Pcm16Test {
    private val edges = shortArrayOf(Short.MIN_VALUE, -1, 0, 1, Short.MAX_VALUE)

    @Test
    fun samplesSurviveARoundTrip() {
        assertArrayEquals(edges, Pcm16.decode(Pcm16.encode(edges, 0, edges.size)))
    }

    @Test
    fun bytesAreLittleEndian() {
        val expected = byteArrayOf(0x34, 0x12, 0xFE.toByte(), 0xFF.toByte())
        assertArrayEquals(expected, Pcm16.encode(shortArrayOf(0x1234, -2), 0, 2))
    }

    @Test
    fun anOddLengthDecodesHalfItsLengthInSamples() {
        assertEquals(2, Pcm16.decode(ByteArray(5)).size)
    }

    @Test
    fun offsetAndLengthSelectAWindow() {
        val bytes = Pcm16.encode(edges, 0, edges.size)
        assertArrayEquals(shortArrayOf(-1, 0), Pcm16.decode(bytes, offset = 2, length = 4))
        assertArrayEquals(byteArrayOf(0xFF.toByte(), 0xFF.toByte(), 0, 0), Pcm16.encode(edges, 1, 2))
    }
}
