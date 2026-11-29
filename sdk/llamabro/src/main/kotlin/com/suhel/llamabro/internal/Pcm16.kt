package com.suhel.llamabro.internal

/** Masks one byte out of an `Int`. */
internal const val BYTE_MASK = 0xFF

/** Bits in a byte, for shifting a multi-byte value. */
internal const val BITS_PER_BYTE = 8

/** Little-endian 16-bit PCM, as upstream's `encode_pcm16` writes it: the one codec the audio paths share. */
internal object Pcm16 {
    private const val SAMPLE_BYTES = 2

    /** The samples in [length] bytes of [bytes] from [offset]; an odd last byte is left out. */
    fun decode(bytes: ByteArray, offset: Int = 0, length: Int = bytes.size - offset): ShortArray =
        ShortArray(length / SAMPLE_BYTES) { i ->
            val at = offset + SAMPLE_BYTES * i
            ((bytes[at].toInt() and BYTE_MASK) or (bytes[at + 1].toInt() shl BITS_PER_BYTE)).toShort()
        }

    /** [length] samples of [pcm] from [offset] as bytes. */
    fun encode(pcm: ShortArray, offset: Int, length: Int): ByteArray {
        val bytes = ByteArray(length * SAMPLE_BYTES)
        for (i in 0 until length) {
            val v = pcm[offset + i].toInt()
            bytes[SAMPLE_BYTES * i] = v.toByte()
            bytes[SAMPLE_BYTES * i + 1] = (v shr BITS_PER_BYTE).toByte()
        }
        return bytes
    }
}
