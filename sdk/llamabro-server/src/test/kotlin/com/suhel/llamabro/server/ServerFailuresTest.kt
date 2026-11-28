package com.suhel.llamabro.server

import com.suhel.llamabro.LlamaBroException
import com.suhel.llamabro.ModelSource
import com.suhel.llamabro.ModelTask
import com.suhel.llamabro.chat
import com.suhel.llamabro.chat.ChatRequest
import com.suhel.llamabro.chat.Message
import com.suhel.llamabro.embed
import com.suhel.llamabro.testing.FakeLlamaBro
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * The mapping from what the SDK raises to what the client sees: upstream's (`format_error_response`). The exceptions
 * are the ones the SDK raises on a fake's scripted errors, through the real error mapping.
 */
class ServerFailuresTest {
    // a chat request that fails as the fake's script says
    private fun chatFailure(script: FakeLlamaBro.() -> Unit): Throwable {
        val fake = FakeLlamaBro(script)
        return runBlocking {
            val model = fake.llamaBro.loadModel(ModelSource.file("/models/alpha.gguf"))
            try {
                model.chat(ChatRequest { messages(Message.user("hi")) }).collect {}
                error("the request didn't fail")
            } catch (e: LlamaBroException) {
                e
            }
        }
    }

    private fun embedFailure(script: FakeLlamaBro.() -> Unit): Throwable {
        val fake = FakeLlamaBro(script)
        return runBlocking {
            val model = fake.llamaBro.loadModel(ModelSource.file("/e.gguf")) { task = ModelTask.Embedding() }
            try {
                model.embed("a long text")
                error("the request didn't fail")
            } catch (e: LlamaBroException) {
                e
            }
        }
    }

    private fun reply(failure: Throwable) = failureReply(failure) ?: error("not answered: $failure")

    @Test
    fun invalidRequestIs400() {
        val reply = reply(chatFailure { error(400, "invalid_request_error", "bad") })
        assertEquals(400, reply.status.value)
        assertEquals("invalid_request_error", reply.type)
        assertEquals(400, reply(IllegalArgumentException("no")).status.value)
        assertEquals(400, reply(IllegalStateException("no")).status.value)
    }

    @Test
    fun notFoundIs404() {
        val reply = reply(chatFailure { error(404, "not_found_error", "no") })
        assertEquals(404, reply.status.value)
        assertEquals("not_found_error", reply.type)
    }

    @Test
    fun permissionIs403() {
        val reply = reply(chatFailure { error(403, "permission_error", "no") })
        assertEquals(403, reply.status.value)
        assertEquals("permission_error", reply.type)
    }

    @Test
    fun authenticationIs401() {
        val reply = reply(chatFailure { error(401, "authentication_error", "no") })
        assertEquals(401, reply.status.value)
        assertEquals("authentication_error", reply.type)
    }

    @Test
    fun notSupportedIs501() {
        val reply = reply(chatFailure { error(501, "not_supported_error", "no") })
        assertEquals(501, reply.status.value)
        assertEquals("not_supported_error", reply.type)
    }

    @Test
    fun contextExceededIs400WithItsCounts() {
        val reply = reply(chatFailure { contextExceeded(promptTokens = 9000, contextSize = 8192) })
        assertEquals(400, reply.status.value)
        assertEquals("exceed_context_size_error", reply.type)
        assertEquals(mapOf("n_prompt_tokens" to 9000, "n_ctx" to 8192), reply.extra)
    }

    @Test
    fun inputTooLongIs500LikeUpstream() {
        val failure = embedFailure { inputTooLong(tokens = 700) }
        assertEquals(LlamaBroException.InputTooLong::class, failure::class)
        val reply = reply(failure)
        assertEquals(500, reply.status.value)
        assertEquals("server_error", reply.type)
    }

    @Test
    fun unavailableAndClosedAre503() {
        val unavailable = reply(chatFailure { error(503, "unavailable_error", "Loading model") })
        assertEquals(503, unavailable.status.value)
        assertEquals("unavailable_error", unavailable.type)

        val fake = FakeLlamaBro { }
        val closed =
            runBlocking {
                val model = fake.llamaBro.loadModel(ModelSource.file("/models/alpha.gguf"))
                model.close()
                try {
                    model.chat(ChatRequest { messages(Message.user("hi")) }).collect {}
                    error("the request didn't fail")
                } catch (e: LlamaBroException) {
                    e
                }
            }
        assertEquals(LlamaBroException.ModelClosed::class, closed::class)
        assertEquals(503, reply(closed).status.value)
    }

    @Test
    fun serverErrorsKeepUpstreamsStatus() {
        assertEquals(429, reply(chatFailure { error(429, "server_error", "slow down") }).status.value)
        assertEquals(502, reply(chatFailure { error(502, "server_error", "bad gateway") }).status.value)
    }

    @Test
    fun foreignExceptionsAreNotAnswered() {
        assertNull(failureReply(RuntimeException("not ours")))
    }
}
