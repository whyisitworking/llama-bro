package com.suhel.llamabro.demo.models

import com.suhel.llamabro.demo.R
import com.suhel.llamabro.demo.text.UiText
import com.suhel.llamabro.demo.text.uiText
import java.util.Locale
import kotlin.math.ceil

/** Numbers as the app writes them. "GB" is 10^9 bytes, "MB" 10^6. */
object Format {
    private const val BYTES_PER_MB = 1_000_000.0
    private const val BYTES_PER_GB = 1_000_000_000.0
    private const val SECONDS_PER_MINUTE = 60

    /** F93 measured about 10 MB/s on Wi-Fi; the estimate on buttons assumes 8. */
    private const val ASSUMED_BYTES_PER_SECOND = 8 * BYTES_PER_MB

    /** From this size up, the library's storage line drops the decimal: "120 GB". */
    private const val WHOLE_GB_FROM_BYTES = 10_000_000_000L

    private const val THOUSAND = 1_000L
    private const val TEN_THOUSAND = 10_000L
    private const val MILLION = 1_000_000L

    /** 412, 880k, 1.2M. */
    fun downloads(count: Long): String =
        when {
            count < THOUSAND -> count.toString()
            count < TEN_THOUSAND -> tenths(count / (THOUSAND / 10)) + "k"
            count < MILLION -> (count / THOUSAND).toString() + "k"
            else -> tenths(count / (MILLION / 10)) + "M"
        }

    /** "2.7 GB", its space one that doesn't break: a size stays on one line with its unit. */
    private fun sizeInGb(bytes: Long): String = String.format(Locale.ROOT, "%.1f\u00A0GB", bytes / BYTES_PER_GB)

    /** As [size], and from 10 GB up without the decimal: "120 GB" (the Models page's storage note). */
    fun storage(bytes: Long): String =
        if (bytes >= WHOLE_GB_FROM_BYTES) {
            String.format(Locale.ROOT, "%.0f\u00A0GB", bytes / BYTES_PER_GB)
        } else {
            size(bytes)
        }

    /** "about 3 min", or "under a minute", for a button. */
    fun downloadTime(bytes: Long): String {
        val seconds = bytes / ASSUMED_BYTES_PER_SECOND
        return if (seconds < SECONDS_PER_MINUTE) "under a minute" else "about ${minutes(seconds)}\u00A0min"
    }

    /**
     * How much of a download has arrived, both numbers in the total's unit a total under
     * a gigabyte reads "35 of 740 MB", any other one decimal of a gigabyte, "0.9 of 3.4 GB". The one progress string:
     * the ring panel, the row's footer and the cancel dialog all say it.
     */
    fun arrived(bytesDone: Long, bytesTotal: Long): String =
        if (bytesTotal < BYTES_PER_GB) {
            "${(bytesDone / BYTES_PER_MB).toLong()} of ${(bytesTotal / BYTES_PER_MB).toLong()}\u00A0MB"
        } else {
            String.format(Locale.ROOT, "%.1f of %.1f\u00A0GB", bytesDone / BYTES_PER_GB, bytesTotal / BYTES_PER_GB)
        }

    /** "under a minute left" or "3 min left": the end of a progress line or of the download notification. */
    fun timeLeftText(etaSeconds: Long): String =
        if (etaSeconds < SECONDS_PER_MINUTE) {
            "under a minute left"
        } else {
            "${minutes(etaSeconds.toDouble())}\u00A0min left"
        }

    /** "about 40 s" or "about 3 min": the time left on a row. */
    fun timeLeft(etaSeconds: Long): String =
        if (etaSeconds < SECONDS_PER_MINUTE) {
            "about ${etaSeconds.coerceAtLeast(1)}\u00A0s"
        } else {
            "about ${minutes(etaSeconds.toDouble())}\u00A0min"
        }

    private fun minutes(seconds: Double): Int = ceil(seconds / SECONDS_PER_MINUTE).toInt()

    /**
     * The non-blank [parts] of a line joined by a middot ("Markdown · 6 passages"). The middot stays with the word
     * before it, a no-break space before it and an ordinary one after, so a line may end with it but never starts with
     * it. The parts keep their own no-break spaces, so a count or a size stays with its noun or unit.
     */
    fun dotted(vararg parts: String?): String =
        parts.mapNotNull { it?.takeIf(String::isNotBlank) }.joinToString("\u00A0· ")

    /** A model's size wherever one shows: "3.4 GB", or "310 MB" under a gigabyte, so none reads "0.0 GB". */
    fun size(bytes: Long): String =
        if (bytes >= BYTES_PER_GB) sizeInGb(bytes) else "${(bytes / BYTES_PER_MB).toLong()}\u00A0MB"

    /** [size], in the phone's language (D264): "3.4 GB", "3,4 GB", or "310 MB" under a gigabyte. */
    fun sizeText(bytes: Long): UiText =
        if (bytes >= BYTES_PER_GB) {
            uiText(R.string.format_gb, bytes / BYTES_PER_GB)
        } else {
            uiText(R.string.format_mb, (bytes / BYTES_PER_MB).toLong())
        }

    /** [storage], in the phone's language. */
    fun storageText(bytes: Long): UiText =
        if (bytes >= WHOLE_GB_FROM_BYTES) uiText(R.string.format_gb_whole, bytes / BYTES_PER_GB) else sizeText(bytes)

    /** [downloadTime], in the phone's language. */
    fun downloadTimeText(bytes: Long): UiText {
        val seconds = bytes / ASSUMED_BYTES_PER_SECOND
        return if (seconds < SECONDS_PER_MINUTE) {
            uiText(R.string.format_under_a_minute)
        } else {
            uiText(R.string.format_about_minutes, minutes(seconds))
        }
    }

    /** [arrived], in the phone's language. */
    fun arrivedText(bytesDone: Long, bytesTotal: Long): UiText =
        if (bytesTotal < BYTES_PER_GB) {
            uiText(
                R.string.format_arrived_mb,
                (bytesDone / BYTES_PER_MB).toLong(),
                (bytesTotal / BYTES_PER_MB).toLong(),
            )
        } else {
            uiText(R.string.format_arrived_gb, bytesDone / BYTES_PER_GB, bytesTotal / BYTES_PER_GB)
        }

    /** [timeLeftText], in the phone's language. */
    fun timeLeftLine(etaSeconds: Long): UiText =
        if (etaSeconds < SECONDS_PER_MINUTE) {
            uiText(R.string.format_under_a_minute_left)
        } else {
            uiText(R.string.format_minutes_left, minutes(etaSeconds.toDouble()))
        }

    /** [timeLeft], in the phone's language. */
    fun timeLeftAbout(etaSeconds: Long): UiText =
        if (etaSeconds < SECONDS_PER_MINUTE) {
            uiText(R.string.format_about_seconds, etaSeconds.coerceAtLeast(1))
        } else {
            uiText(R.string.format_about_minutes, minutes(etaSeconds.toDouble()))
        }

    /** [dotted], of lines in the phone's language: the parts that say something, the design's middle dot between. */
    fun dottedText(vararg parts: UiText?): UiText = UiText.Dotted(parts.filterNotNull())

    /** [tenthsOfUnit] is a count of tenths: 12 gives "1.2", 10 gives "1". */
    private fun tenths(tenthsOfUnit: Long): String =
        if (tenthsOfUnit % 10 == 0L) (tenthsOfUnit / 10).toString() else "${tenthsOfUnit / 10}.${tenthsOfUnit % 10}"
}
