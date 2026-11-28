package com.suhel.llamabro.internal

import com.suhel.llamabro.audio.SpeechAudio

/**
 * A streamed WAV as upstream writes it (one header with unknown sizes, then 16-bit PCM in chunks of any length): the
 * header gives the rate and channels, and each later chunk becomes samples, an odd byte carried to the next.
 */
internal class WavStream {
    private var header = ByteArray(0)
    private var rate = 0
    private var channels = 0

    /** Whether the header was read and the samples began. */
    var started = false
        private set
    private var carry: Byte? = null

    /** The samples [bytes] completes, or null while the header is still arriving or nothing whole is left. */
    fun feed(bytes: ByteArray): SpeechAudio? {
        var data = bytes
        if (!started) {
            header += bytes
            val at = dataStart(header) ?: return null
            started = true
            data = header.copyOfRange(at, header.size)
            header = ByteArray(0)
        }
        val pending = carry
        val all = if (pending != null) byteArrayOf(pending) + data else data
        val whole = all.size / 2 * 2
        carry = if (whole < all.size) all[all.size - 1] else null
        if (whole == 0) return null
        val pcm = Pcm16.decode(all, 0, whole)
        return SpeechAudio(rate, channels, pcm)
    }

    /** Where the samples begin, once the `fmt ` and `data` chunk headers are in; reads the format on the way. */
    private fun dataStart(h: ByteArray): Int? {
        if (h.size < RIFF_HEADER) return null
        unreadable(h.ascii(0) == "RIFF" && h.ascii(WAVE_AT) == "WAVE") { "the speech isn't WAV" }
        var at = RIFF_HEADER
        while (at + CHUNK_HEADER <= h.size) {
            val id = h.ascii(at)
            val size = h.u32(at + 4)
            when (id) {
                "fmt " -> {
                    if (at + CHUNK_HEADER + FMT_BITS_AT + 2 > h.size) return null
                    channels = h.u16(at + CHUNK_HEADER + FMT_CHANNELS_AT)
                    rate = h.u32(at + CHUNK_HEADER + FMT_RATE_AT).toInt()
                    val bits = h.u16(at + CHUNK_HEADER + FMT_BITS_AT)
                    unreadable(bits == PCM_BITS) { "the speech is $bits-bit, not 16-bit PCM" }
                }

                "data" -> {
                    unreadable(rate > 0) { "the speech's WAV has no format before its data" }
                    return at + CHUNK_HEADER
                }
            }
            at += CHUNK_HEADER + size.toInt() + (size.toInt() and 1)
        }
        return null
    }

    /** Speech the server sent that can't be read is the server's fault, an SDK error, not the caller's misuse. */
    private inline fun unreadable(ok: Boolean, message: () -> String) {
        if (!ok) throw ErrorMapping.unreadable("speech", message())
    }

    private fun ByteArray.ascii(at: Int) = decodeToString(at, at + ID)

    private fun ByteArray.u16(at: Int) =
        (this[at].toInt() and BYTE_MASK) or ((this[at + 1].toInt() and BYTE_MASK) shl BITS_PER_BYTE)

    private fun ByteArray.u32(at: Int): Long = u16(at).toLong() or (u16(at + 2).toLong() shl 2 * BITS_PER_BYTE)

    private companion object {
        const val ID = 4
        const val RIFF_HEADER = 12
        const val WAVE_AT = 8
        const val CHUNK_HEADER = 8
        const val FMT_CHANNELS_AT = 2
        const val FMT_RATE_AT = 4
        const val FMT_BITS_AT = 14
        const val PCM_BITS = 16
    }
}
