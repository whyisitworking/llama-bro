package com.suhel.llamabro.demo.ui.server

import com.suhel.llamabro.demo.R
import com.suhel.llamabro.demo.data.MILLIS_PER_SECOND
import com.suhel.llamabro.demo.models.Format
import com.suhel.llamabro.demo.server.LogLine
import com.suhel.llamabro.demo.server.Thermal
import com.suhel.llamabro.demo.text.DOT
import com.suhel.llamabro.demo.text.UiText
import com.suhel.llamabro.demo.text.Untranslated
import com.suhel.llamabro.demo.text.asUiText
import com.suhel.llamabro.demo.text.uiPlural
import com.suhel.llamabro.demo.text.uiText
import java.text.NumberFormat
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * One request in the page's log: what was asked ([title], its method and path as sent), when, by whom and how much
 * ([line]), and its [status].
 */
data class LogRow(val title: String, val line: UiText, val status: String)

/** The Server page's words for the server's numbers: the masked key, the log, the speed and the heat. */
object ServerFormat {
    /** [key] while it is hidden, in its row and in every snippet: a dot for each character, its dashes kept. */
    fun masked(key: String): String = key.map { if (it == '-') it else '•' }.joinToString("")

    fun url(address: String, port: Int) = "http://$address:$port"

    /**
     * "Mac · Chrome": a browser's user agent as the pairing question names the computer, its system and its browser;
     * null when the agent names neither. Only the common ones: anything else is left out rather than guessed.
     */
    fun device(userAgent: String?): String? {
        val agent = userAgent.orEmpty()
        val system = SYSTEMS.firstOrNull { (mark, _) -> mark in agent }?.second
        val browser = BROWSERS.firstOrNull { (mark, _) -> mark in agent }?.second
        return listOfNotNull(system, browser).joinToString(DOT).ifEmpty { null }
    }

    /** "1 of 2 busy": the requests being answered of the ones the model takes at once. */
    fun busy(busy: Int, slots: Int): UiText = uiPlural(R.plurals.server_slots_busy, busy, busy, slots)

    /**
     * "12:04:51 · 192.168.1.12 · 1,912 in / 233 out · 14.1 s" under "POST /v1/messages"; a request turned away before
     * the model is "turned away" under its path.
     */
    fun logRow(line: LogLine, zone: ZoneId, locale: Locale): LogRow {
        val time = time(line, zone, locale)
        val count = NumberFormat.getIntegerInstance(locale)
        val facts =
            if (line.method == null) {
                listOf(uiText(R.string.server_turned_away))
            } else {
                listOfNotNull(
                    if (line.promptTokens != null && line.predictedTokens != null) {
                        uiText(
                            R.string.server_tokens_in_out,
                            count.format(line.promptTokens),
                            count.format(line.predictedTokens),
                        )
                    } else {
                        null
                    },
                    line.millis?.let(::seconds),
                )
            }
        val title = if (line.method == null) line.path else "${line.method} ${line.path}"
        val said = Format.dottedText(time.asUiText(), line.client.asUiText(), *facts.toTypedArray())
        return LogRow(title, said, line.status.toString())
    }

    private fun time(line: LogLine, zone: ZoneId, locale: Locale): String =
        DateTimeFormatter.ofPattern("HH:mm:ss", locale).format(Instant.ofEpochMilli(line.time).atZone(zone))

    /** "18.4 tok/s", from [RequestLog.tokensPerSecond]. */
    @Untranslated("tok/s, the unit llama-server reports in")
    fun speed(tokensPerSecond: Double, locale: Locale): String = "${number(tokensPerSecond, locale)} tok/s"

    /** [speed]'s number alone, "18.4", for where the unit is written beside it. */
    fun number(tokensPerSecond: Double, locale: Locale): String = String.format(locale, "%.1f", tokensPerSecond)

    /** "1 of 2": the requests being answered of the ones the model takes at once. */
    fun slots(busy: Int, slots: Int): UiText = uiText(R.string.server_slots, busy, slots)

    /** Android's thermal status in one word, "Light": what the page and the docked view say under "Throttling". */
    fun heat(thermal: Thermal): UiText = uiText(HEAT.getOrElse(thermal.status) { HEAT.last() })

    /** "POST /v1/messages · 200 · 12:04:51": the newest request, in a line, as the server logs it. */
    fun lastRequest(line: LogLine, zone: ZoneId, locale: Locale): String {
        val row = logRow(line, zone, locale)
        return listOf(row.title, row.status, time(line, zone, locale)).joinToString(DOT)
    }

    private fun seconds(millis: Long): UiText = uiText(R.string.server_seconds, millis.toDouble() / MILLIS_PER_SECOND)

    /** `THERMAL_STATUS_NONE` to `THERMAL_STATUS_SHUTDOWN`, in the order of their values. */
    private val HEAT =
        listOf(
            R.string.server_heat_none,
            R.string.server_heat_light,
            R.string.server_heat_moderate,
            R.string.server_heat_severe,
            R.string.server_heat_critical,
            R.string.server_heat_emergency,
            R.string.server_heat_shutdown,
        )

    // first match wins: Android's agent says Linux too, and Edge's and Opera's say Chrome
    @Untranslated("systems' and browsers' own names")
    private val SYSTEMS =
        listOf(
            "iPhone" to "iPhone",
            "iPad" to "iPad",
            "Android" to "Android",
            "CrOS" to "ChromeOS",
            "Macintosh" to "Mac",
            "Windows" to "Windows",
            "Linux" to "Linux",
        )

    @Untranslated("systems' and browsers' own names")
    private val BROWSERS =
        listOf(
            "Edg/" to "Edge",
            "OPR/" to "Opera",
            "Firefox/" to "Firefox",
            "CriOS/" to "Chrome",
            "Chrome/" to "Chrome",
            "Safari/" to "Safari",
            "curl/" to "curl",
        )
}
