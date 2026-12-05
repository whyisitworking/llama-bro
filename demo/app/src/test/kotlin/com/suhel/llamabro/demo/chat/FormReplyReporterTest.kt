package com.suhel.llamabro.demo.chat

import com.sun.net.httpserver.HttpServer
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.InetSocketAddress
import java.net.URLDecoder

/** What a report sends and what counts as sent (D265), against a server on this machine; no real network. */
class FormReplyReporterTest {
    private class Seen(val method: String, val type: String?, val body: String)

    private val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
    private var status = 200
    private var seen: Seen? = null

    init {
        server.createContext("/form") { exchange ->
            val type = exchange.requestHeaders.getFirst("Content-Type")
            seen = Seen(exchange.requestMethod, type, exchange.requestBody.readBytes().decodeToString())
            if (status == 302) exchange.responseHeaders.add("Location", "http://127.0.0.1/elsewhere")
            exchange.sendResponseHeaders(status, -1)
            exchange.close()
        }
        server.start()
    }

    @After fun stop() = server.stop(0)

    private val url get() = "http://127.0.0.1:${server.address.port}/form"

    private val report = ReplyReport("the reply", "the question", "unsloth/Qwen3.5-0.8B-GGUF", "Q4_K_M", "a note")

    private fun fields(body: String) =
        body.split("&").associate { pair ->
            pair.substringBefore("=") to URLDecoder.decode(pair.substringAfter("="), "UTF-8")
        }

    @Test fun itPostsExactlyTheSixFieldsAsAFormInUtf8() =
        runBlocking {
            assertTrue(FormReplyReporter("1.2.3", url).send(report))
            val request = checkNotNull(seen)
            assertEquals("POST", request.method)
            assertEquals("application/x-www-form-urlencoded; charset=UTF-8", request.type)
            assertEquals(
                mapOf(
                    "entry.35012341" to "the reply",
                    "entry.362741848" to "the question",
                    "entry.1858962522" to "unsloth/Qwen3.5-0.8B-GGUF",
                    "entry.1593624494" to "Q4_K_M",
                    "entry.5525374" to "1.2.3",
                    "entry.1771639355" to "a note",
                ),
                fields(request.body),
            )
        }

    @Test fun wordsOfAnyScriptAndSeparatorsArriveWhole() =
        runBlocking {
            val text = "Ça va ? 日本語 & a=b+c 😀\nline two"
            assertTrue(FormReplyReporter("1", url).send(report.copy(reply = text, note = text)))
            val sent = fields(checkNotNull(seen).body)
            assertEquals(text, sent["entry.35012341"])
            assertEquals(text, sent["entry.1771639355"])
        }

    @Test fun eachFieldIsCutAtEightThousandCharacters() {
        val long = "x".repeat(9_000)
        val fields =
            FormReplyReporter.fields(ReplyReport(long, long, long, long, long), appVersion = long).associate { it }
        assertEquals(6, fields.size)
        assertTrue(fields.values.all { it.length == FormReplyReporter.FIELD_LIMIT })
        assertEquals(8_000, FormReplyReporter.FIELD_LIMIT)
    }

    @Test fun aFieldUnderTheLimitIsNotTouched() {
        val exact = "y".repeat(FormReplyReporter.FIELD_LIMIT)
        val fields = FormReplyReporter.fields(report.copy(reply = exact), "1").toMap()
        assertEquals(exact, fields["entry.35012341"])
    }

    @Test fun aCutNeverSplitsACharacterOutsideTheBasicPlane() {
        val text = "x".repeat(FormReplyReporter.FIELD_LIMIT - 1) + "😀"
        val cut = FormReplyReporter.fields(report.copy(reply = text), "1").toMap().getValue("entry.35012341")
        assertEquals("x".repeat(FormReplyReporter.FIELD_LIMIT - 1), cut)
    }

    @Test fun anUnknownQuantAndNoQuestionAreSentEmpty() =
        runBlocking {
            assertTrue(FormReplyReporter("1", url).send(report.copy(message = "", quant = "")))
            val sent = fields(checkNotNull(seen).body)
            assertEquals("", sent["entry.362741848"])
            assertEquals("", sent["entry.1593624494"])
            assertEquals(6, sent.size)
        }

    @Test fun onlyA200IsSent() =
        runBlocking {
            for (code in listOf(400, 404, 500, 503)) {
                status = code
                assertFalse("$code", FormReplyReporter("1", url).send(report))
            }
        }

    @Test fun aRedirectIsNotSent() =
        runBlocking {
            status = 302
            assertFalse(FormReplyReporter("1", url).send(report))
        }

    @Test fun aServerThatIsNotThereIsNotSent() =
        runBlocking {
            val closed = url
            server.stop(0)
            assertFalse(FormReplyReporter("1", closed).send(report))
        }

    @Test fun aMalformedAddressIsNotSent() =
        runBlocking {
            assertFalse(FormReplyReporter("1", "not a url").send(report))
        }
}
