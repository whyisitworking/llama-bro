package com.suhel.llamabro.demo.chat

import android.net.TrafficStats
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/**
 * What a person sends the developer about a reply (D265), and all of it: the words of the [reply] and of the
 * [message] it answers, the model's [repository] and [quant] (empty when unknown), and the person's own [note]. The app
 * adds only its version.
 */
data class ReplyReport(
    val reply: String,
    val message: String,
    val repository: String,
    val quant: String,
    val note: String,
)

/** Sends a [ReplyReport] to the developer (D265); false when it did not arrive. */
fun interface ReplyReporter {
    suspend fun send(report: ReplyReport): Boolean
}

/**
 * Posts a report to the developer's Google Form, from inside the app (D265): one form-encoded request, no account and
 * no identifier of the phone. Google Forms answers 200 to an accepted response, so anything else, a redirect included,
 * or a failure to connect, is a report not sent.
 */
class FormReplyReporter(
    private val appVersion: String,
    private val url: String = FORM_URL,
    private val io: CoroutineDispatcher = Dispatchers.IO,
) : ReplyReporter {
    override suspend fun send(report: ReplyReport): Boolean = withContext(io) { post(body(report, appVersion)) }

    private fun post(body: ByteArray): Boolean {
        // debug builds fail an untagged socket (D240)
        val before = TrafficStats.getThreadStatsTag()
        TrafficStats.setThreadStatsTag(REPORT_SOCKETS)
        var connection: HttpURLConnection? = null
        return try {
            connection = URL(url).openConnection() as HttpURLConnection
            connection.requestMethod = "POST"
            connection.connectTimeout = TIMEOUT_MILLIS
            connection.readTimeout = TIMEOUT_MILLIS
            connection.instanceFollowRedirects = false
            connection.doOutput = true
            connection.setFixedLengthStreamingMode(body.size)
            connection.setRequestProperty("Content-Type", "application/x-www-form-urlencoded; charset=UTF-8")
            connection.outputStream.use { it.write(body) }
            connection.responseCode == HttpURLConnection.HTTP_OK
        } catch (_: IOException) {
            false
        } finally {
            connection?.disconnect()
            TrafficStats.setThreadStatsTag(before)
        }
    }

    companion object {
        /** The form's response address, public. */
        const val FORM_URL =
            "https://docs.google.com/forms/d/e/1FAIpQLSdkFW2Ta-D3zazadSero1nvZq8V9JOqvC7PdXylG31p5TAyiQ/formResponse"

        /** The most characters of any one field: a longer one is cut. */
        const val FIELD_LIMIT = 8_000

        private const val TIMEOUT_MILLIS = 15_000

        // "LB" and 3: the demo's own sockets, next to the SDK's tags
        private const val REPORT_SOCKETS = 0x4C42_0003

        /** The form's fields, by the entry each is. */
        internal fun fields(report: ReplyReport, appVersion: String): List<Pair<String, String>> =
            listOf(
                "entry.35012341" to report.reply,
                "entry.362741848" to report.message,
                "entry.1858962522" to report.repository,
                "entry.1593624494" to report.quant,
                "entry.5525374" to appVersion,
                "entry.1771639355" to report.note,
            ).map { (entry, value) -> entry to value.cut() }

        internal fun body(report: ReplyReport, appVersion: String): ByteArray =
            fields(report, appVersion)
                .joinToString("&") { (entry, value) -> "$entry=${URLEncoder.encode(value, "UTF-8")}" }
                .toByteArray(Charsets.UTF_8)

        // never between the halves of a character outside the basic plane
        private fun String.cut(): String =
            if (length <= FIELD_LIMIT) {
                this
            } else {
                take(if (this[FIELD_LIMIT - 1].isHighSurrogate()) FIELD_LIMIT - 1 else FIELD_LIMIT)
            }
    }
}
