package com.suhel.llamabro.demo.models

import com.suhel.llamabro.demo.R
import com.suhel.llamabro.demo.text.UiText
import com.suhel.llamabro.demo.text.uiText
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

    private fun minutes(seconds: Double): Int = ceil(seconds / SECONDS_PER_MINUTE).toInt()

    /**
     * A model's size wherever one shows, in the phone's language (D264): "3.4 GB", "3,4 GB", or "310 MB" under a
     * gigabyte, so none reads "0.0 GB". Its space doesn't break: a size stays on one line with its unit.
     */
    fun sizeText(bytes: Long): UiText =
        if (bytes >= BYTES_PER_GB) {
            uiText(R.string.format_gb, bytes / BYTES_PER_GB)
        } else {
            uiText(R.string.format_mb, (bytes / BYTES_PER_MB).toLong())
        }

    /** As [sizeText], and from 10 GB up without the decimal: "120 GB" (the Models page's storage note). */
    fun storageText(bytes: Long): UiText =
        if (bytes >= WHOLE_GB_FROM_BYTES) uiText(R.string.format_gb_whole, bytes / BYTES_PER_GB) else sizeText(bytes)

    /** "about 3 min", or "under a minute", for a button. */
    fun downloadTimeText(bytes: Long): UiText {
        val seconds = bytes / ASSUMED_BYTES_PER_SECOND
        return if (seconds < SECONDS_PER_MINUTE) {
            uiText(R.string.format_under_a_minute)
        } else {
            uiText(R.string.format_about_minutes, minutes(seconds))
        }
    }

    /**
     * How much of a download has arrived, both numbers in the total's unit: a total under a gigabyte reads "35 of 740
     * MB", any other one decimal of a gigabyte, "0.9 of 3.4 GB". The one progress line: the ring panel, the row's
     * footer and the cancel dialog all say it.
     */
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

    /** "under a minute left" or "3 min left": the end of a progress line or of the download notification. */
    fun timeLeftLine(etaSeconds: Long): UiText =
        if (etaSeconds < SECONDS_PER_MINUTE) {
            uiText(R.string.format_under_a_minute_left)
        } else {
            uiText(R.string.format_minutes_left, minutes(etaSeconds.toDouble()))
        }

    /** "about 40 s" or "about 3 min": the time left on a row. */
    fun timeLeftAbout(etaSeconds: Long): UiText =
        if (etaSeconds < SECONDS_PER_MINUTE) {
            uiText(R.string.format_about_seconds, etaSeconds.coerceAtLeast(1))
        } else {
            uiText(R.string.format_about_minutes, minutes(etaSeconds.toDouble()))
        }

    /**
     * The parts of a line that say something, the design's middle dot between ("Markdown · 6 passages"). The dot stays
     * with the part before it, so a line may end with it but never starts with it (`DOT`).
     */
    fun dottedText(vararg parts: UiText?): UiText = UiText.Dotted(parts.filterNotNull())

    /** [tenthsOfUnit] is a count of tenths: 12 gives "1.2", 10 gives "1". */
    private fun tenths(tenthsOfUnit: Long): String =
        if (tenthsOfUnit % 10 == 0L) (tenthsOfUnit / 10).toString() else "${tenthsOfUnit / 10}.${tenthsOfUnit % 10}"
}
