package com.suhel.llamabro.server

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.Collections

/** A request written by hand, so its `Host` and bytes are the test's: `HttpURLConnection` fixes both. */
private suspend fun raw(port: Int, request: String, address: String = "127.0.0.1"): Reply =
    withContext(Dispatchers.IO) {
        Socket(address, port).use { socket ->
            socket.getOutputStream().apply {
                write(request.toByteArray(Charsets.ISO_8859_1))
                flush()
            }
            val text = socket.getInputStream().readBytes().toString(Charsets.ISO_8859_1)
            val (head, body) = text.split("\r\n\r\n", limit = 2).let { it[0] to it.getOrElse(1) { "" } }
            val lines = head.split("\r\n")
            Reply(
                lines.first().split(" ")[1].toInt(),
                body,
                lines.drop(1).associate { it.substringBefore(":").lowercase() to it.substringAfter(":").trim() },
            )
        }
    }

private fun get(path: String, vararg headers: String) =
    "GET $path HTTP/1.1\r\n" + headers.joinToString("") { "$it\r\n" } + "Connection: close\r\n\r\n"

class CorsTest {
    private val origin = mapOf("Origin" to "http://laptop.local:3000")

    private val allowedHeaders = "authorization, x-api-key, anthropic-version, content-type"

    @Test
    fun noneSendsNoCorsHeaders() =
        withServer { _, port ->
            val reply = call(port, "/health", headers = mapOf("Origin" to "http://127.0.0.1:$port"))
            assertEquals(200, reply.status)
            assertNull(reply.headers["access-control-allow-origin"])
        }

    // upstream's `--cors localhost`: another origin is refused, in the server's error shape, before the key (D215)
    @Test
    fun noneRefusesACrossOriginRequestWith403() =
        withServer(
            ServerConfig {
                port = 0
                apiKey = "sesame"
            },
        ) { _, port ->
            listOf("/health", "/v1/models", "/v1/chat/completions").forEach { path ->
                val reply = call(port, path, "POST", origin + mapOf("Authorization" to "Bearer sesame"), "{}")
                assertEquals(path, 403, reply.status)
                val error =
                    Json
                        .parseToJsonElement(reply.body)
                        .jsonObject
                        .getValue("error")
                        .jsonObject
                assertEquals(403, error.getValue("code").jsonPrimitive.int)
                assertEquals("permission_error", error.getValue("type").jsonPrimitive.content)
                assertNull(reply.headers["access-control-allow-origin"])
            }
        }

    @Test
    fun noneLetsASameOriginRequestAndOneWithoutOriginPass() =
        withServer { _, port ->
            val same = mapOf("Origin" to "http://127.0.0.1:$port")
            assertEquals(404, call(port, "/no-such-route", headers = same).status)
            assertEquals(404, call(port, "/no-such-route").status)
            // a browser's cross-site no-cors request carries no Origin but says where it came from
            assertEquals(
                403,
                call(port, "/no-such-route", "POST", mapOf("Sec-Fetch-Site" to "cross-site"), "{}").status,
            )
            assertEquals(
                404,
                call(port, "/no-such-route", "POST", mapOf("Sec-Fetch-Site" to "same-origin"), "{}").status,
            )
        }

    @Test
    fun anyEchoesTheOriginOnEveryReplyAnErrorToo() =
        withServer(
            ServerConfig {
                port = 0
                cors = Cors.Any
                apiKey = "sesame"
            },
        ) { _, port ->
            val unauthorised = call(port, "/v1/models", headers = origin)
            assertEquals(401, unauthorised.status)
            assertEquals("http://laptop.local:3000", unauthorised.headers["access-control-allow-origin"])
            // credentials are named on an OPTIONS answer only, as upstream does
            assertNull(unauthorised.headers["access-control-allow-credentials"])
            val authorised = call(port, "/v1/models", headers = origin + mapOf("Authorization" to "Bearer sesame"))
            assertEquals("http://laptop.local:3000", authorised.headers["access-control-allow-origin"])
            // another site's POST is not refused under Any
            assertEquals(
                404,
                call(port, "/no-such-route", "POST", origin + mapOf("Authorization" to "sesame"), "{}").status,
            )
        }

    // upstream sets the header from the Origin whatever it holds, so without one its value is empty
    @Test
    fun anyWithoutAnOriginSetsAnEmptyAllowOrigin() =
        withServer(
            ServerConfig {
                port = 0
                cors = Cors.Any
            },
        ) { _, port ->
            assertEquals("", call(port, "/health").headers["access-control-allow-origin"])
        }

    @Test
    fun anyAnswersPreflight() =
        withServer(
            ServerConfig {
                port = 0
                cors = Cors.Any
                apiKey = "sesame"
            },
        ) { _, port ->
            val preflight =
                origin +
                    mapOf(
                        "Access-Control-Request-Method" to "POST",
                        "Access-Control-Request-Headers" to "authorization,content-type,x-api-key",
                    )
            // no key: a browser's preflight never carries one
            val reply = call(port, "/v1/chat/completions", method = "OPTIONS", headers = preflight)
            assertEquals(200, reply.status)
            // upstream's default: the origin echoed, credentials allowed, its methods and its header list (D215)
            assertEquals("http://laptop.local:3000", reply.headers["access-control-allow-origin"])
            assertEquals("true", reply.headers["access-control-allow-credentials"])
            // the list this server named before D215, not upstream's `*`, which never covers Authorization (F203)
            assertEquals(allowedHeaders, reply.headers["access-control-allow-headers"])
            assertEquals("GET, POST, DELETE, OPTIONS", reply.headers["access-control-allow-methods"])
            assertEquals(
                "http://laptop.local:3000",
                call(port, "/health", headers = origin).headers["access-control-allow-origin"],
            )
        }

    // upstream answers every OPTIONS blank, before the key and whatever the path (D215)
    @Test
    fun everyOptionsIsABlank200BeforeTheKeyWhateverCorsIs() =
        listOf(Cors.None, Cors.Any).forEach { cors ->
            withServer(
                ServerConfig {
                    port = 0
                    this.cors = cors
                    apiKey = "sesame"
                },
            ) { _, port ->
                listOf("/v1/chat/completions", "/no-such-route", "/v1/models", "/health").forEach { path ->
                    listOf(emptyMap(), origin).forEach { headers ->
                        val reply = call(port, path, method = "OPTIONS", headers = headers)
                        assertEquals("$cors $path", 200, reply.status)
                        assertEquals("", reply.body)
                        assertTrue(reply.headers.getValue("content-type").startsWith("text/html"))
                        assertEquals("true", reply.headers["access-control-allow-credentials"])
                        assertEquals("GET, POST, DELETE, OPTIONS", reply.headers["access-control-allow-methods"])
                        assertEquals(allowedHeaders, reply.headers["access-control-allow-headers"])
                    }
                }
            }
        }

    // Cors.None allows no origin, as upstream's `localhost`: the page's browser still refuses the answers
    @Test
    fun noneAllowsNoOriginOnOptions() =
        withServer { _, port ->
            assertNull(
                call(port, "/v1/models", method = "OPTIONS", headers = origin).headers["access-control-allow-origin"],
            )
        }

    // the DNS rebinding guard: a page whose own name resolves to the loopback address sends that name as its Host
    @Test
    fun noneRefusesAForeignHostOnLoopback() =
        withServer { server, port ->
            val rejected = Collections.synchronizedList(mutableListOf<ServerEvent.Rejected>())
            val collecting =
                server.events
                    .onEach { if (it is ServerEvent.Rejected) rejected += it }
                    .launchIn(CoroutineScope(Dispatchers.Unconfined))
            val reply = raw(port, get("/health", "Host: evil.example:$port"))
            assertEquals(403, reply.status)
            assertEquals(200, raw(port, get("/health", "Host: localhost:$port")).status)
            assertEquals(200, raw(port, get("/health", "Host: [::1]:$port")).status)
            eventually { rejected.size == 1 }
            collecting.cancel()
            // the same event the key, throttle and pairing rejections emit
            assertEquals(ServerEvent.Rejected("127.0.0.1", "/health", 403, "cross-origin request"), rejected.single())
        }

    @Test
    fun noneEmitsRejectedForACrossOriginRequest() =
        withServer { server, port ->
            val rejected = Collections.synchronizedList(mutableListOf<ServerEvent.Rejected>())
            val collecting =
                server.events
                    .onEach { if (it is ServerEvent.Rejected) rejected += it }
                    .launchIn(CoroutineScope(Dispatchers.Unconfined))
            assertEquals(403, call(port, "/v1/models", headers = origin).status)
            eventually { rejected.size == 1 }
            collecting.cancel()
            assertEquals(
                ServerEvent.Rejected("127.0.0.1", "/v1/models", 403, "cross-origin request"),
                rejected.single(),
            )
        }

    // an IPv6 loopback connection has the JVM's `0:0:0:0:0:0:0:1` as its local address, not `::1`
    @Test
    fun noneGuardsAnIpv6LoopbackConnectionToo() {
        val v6 = runCatching { ServerSocket(0, 1, InetAddress.getByName("::1")).use { true } }.getOrDefault(false)
        assumeTrue("this host has no IPv6 loopback", v6)
        withServer(
            ServerConfig {
                port = 0
                host = "::"
            },
        ) { _, port ->
            assertEquals(403, raw(port, get("/health", "Host: evil.example:$port"), "::1").status)
            assertEquals(200, raw(port, get("/health", "Host: [::1]:$port"), "::1").status)
            assertEquals(200, raw(port, get("/health", "Host: localhost:$port"), "::1").status)
        }
    }

    // a non-loopback bind passes any Host: only a loopback connection can be rebound
    @Test
    fun noneLetsAnyHostThroughOnAnAllInterfacesBindFromAnotherAddress() =
        withServer(
            ServerConfig {
                port = 0
                host = "0.0.0.0"
            },
        ) { _, port ->
            // the test client reaches it over 127.0.0.1, so its local address is loopback and the guard applies
            assertEquals(403, raw(port, get("/health", "Host: evil.example:$port")).status)
            assertEquals(200, raw(port, get("/health", "Host: 127.0.0.1:$port")).status)
        }

    // every reply under Any carries the echoed Origin, whoever produced it
    @Test
    fun anyEchoesTheOriginOn404And413And429() {
        val limited =
            ServerConfig {
                port = 0
                cors = Cors.Any
                apiKey = "sesame"
                maxBodyBytes = 1_024
            }
        withServer(limited, FakeServed()) { _, port ->
            val auth = origin + mapOf("Authorization" to "Bearer sesame")
            val notFound = call(port, "/no-such-route", headers = auth)
            assertEquals(404, notFound.status)
            assertEquals("http://laptop.local:3000", notFound.headers["access-control-allow-origin"])
            val tooBig = call(port, "/v1/chat/completions", "POST", auth, "x".repeat(4_096))
            assertEquals(413, tooBig.status)
            assertEquals("http://laptop.local:3000", tooBig.headers["access-control-allow-origin"])
            val wrong = origin + mapOf("Authorization" to "Bearer nope")
            repeat(5) { assertEquals(401, call(port, "/v1/models", headers = wrong).status) }
            val throttled = call(port, "/v1/models", headers = wrong)
            assertEquals(429, throttled.status)
            assertEquals("http://laptop.local:3000", throttled.headers["access-control-allow-origin"])
        }
    }

    // Ktor refuses a control character in a header value; upstream's httplib drops such a field, so no header, no 500
    @Test
    fun anyLeavesOutAnOriginKtorWouldRefuseAsAHeader() =
        withServer(
            ServerConfig {
                port = 0
                cors = Cors.Any
            },
        ) { _, port ->
            val reply = raw(port, get("/health", "Host: localhost:$port", "Origin: http://a\u0001b"))
            assertEquals(200, reply.status)
            assertNull(reply.headers["access-control-allow-origin"])
        }
}
