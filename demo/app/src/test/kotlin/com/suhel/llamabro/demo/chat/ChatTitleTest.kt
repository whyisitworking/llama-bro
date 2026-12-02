package com.suhel.llamabro.demo.chat

import com.suhel.llamabro.ModelSource
import com.suhel.llamabro.demo.data.Exchange
import com.suhel.llamabro.demo.data.settings.LoadConfig
import com.suhel.llamabro.demo.runtime.ModelHost
import com.suhel.llamabro.demo.runtime.use
import com.suhel.llamabro.hub.HfModel
import com.suhel.llamabro.testing.FakeLlamaBro
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** A title's request and what is taken from its answer (D220): upstream's, with our limits. */
class ChatTitleTest {
    @Test fun thePromptIsUpstreamsAndTakesTheWordsAsTheyAre() {
        // words that look like upstream's placeholders, or a replacement pattern, stay words
        val prompt = ChatTitle.prompt(Exchange("what is {{ASSISTANT}} for $1?", "A placeholder."))
        assertEquals(
            "Based on the following interaction, generate a short, concise title (maximum 6-8 words) that captures " +
                "the main topic. Return ONLY the title text, nothing else. Do not use quotes.\n\n" +
                "User: what is {{ASSISTANT}} for $1?\n\nAssistant: A placeholder.\n\nTitle:",
            prompt,
        )
    }

    @Test fun anAnswerIsCleanedAsUpstreamCleansIt() {
        assertEquals("Weekend plans", ChatTitle.of("  Weekend plans \n"))
        assertEquals("Weekend plans", ChatTitle.of("Title: Weekend plans"))
        assertEquals("Weekend plans", ChatTitle.of("SUBJECT:   Weekend plans"))
        assertEquals("Weekend plans", ChatTitle.of("topic: \"Weekend plans\""))
        assertEquals("a \"quoted\" word stays", "Why \"why\" matters", ChatTitle.of("Why \"why\" matters"))
    }

    @Test fun onlyAModelOfABillionParametersOrMoreWritesTitles() {
        assertFalse("Qwen3.5 0.8B's are often poor", ChatTitle.isWrittenBy(800_000_000L))
        assertFalse(ChatTitle.isWrittenBy(999_999_999L))
        assertTrue(ChatTitle.isWrittenBy(1_000_000_000L))
        assertTrue("Qwen3.5 4B", ChatTitle.isWrittenBy(4_000_000_000L))
    }

    @Test fun anAnswerIsOneLine() {
        assertEquals("Weekend plans", ChatTitle.of("\n\n\"Weekend plans\"\n\nThis title says what it is about."))
        assertEquals("Weekend plans", ChatTitle.of("Title:\nWeekend plans"))
    }

    @Test fun anAnswerThatIsNoTitleIsNone() {
        for (answer in listOf(
            "",
            " \n ",
            "Title:",
            "\"\"",
            "Hi",
            "x".repeat(81),
        )) {
            assertNull(answer, ChatTitle.of(answer))
        }
        assertEquals("three characters are enough", "Tea", ChatTitle.of("Tea"))
        assertEquals("80 fit", "x".repeat(80), ChatTitle.of("x".repeat(80)))
    }

    @Test fun theRequestIsOneUserMessageWithNoThinkingAndACap() =
        withModel { fake, host ->
            fake.reply { content("Weekend plans") }
            assertEquals("Weekend plans", host.borrow(key) { sdkTitle(it, "the prompt") })
            val body = fake.chatRequests.single()
            assertTrue(body, body.contains("\"role\":\"user\"") && body.contains("the prompt"))
            assertFalse(body, body.contains("\"role\":\"system\""))
            assertTrue(body, body.contains("\"enable_thinking\":false"))
            assertTrue(body, body.contains("\"max_tokens\":32"))
            assertFalse("no sampling of ours", body.contains("temperature"))
        }

    @Test fun anAnswerCutAtTheLimitIsNone() =
        withModel { fake, host ->
            fake.reply {
                content("A title that goes on and on and")
                finishLength()
            }
            assertNull(host.borrow(key) { sdkTitle(it, "the prompt") })
        }

    private val key = HfModel.parse("unsloth/Qwen3.5-0.8B-GGUF:Q4_K_M")

    private fun withModel(test: suspend (FakeLlamaBro, ModelHost) -> Unit) =
        runBlocking {
            val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
            FakeLlamaBro().use { fake ->
                val host = ModelHost(fake.llamaBro, { ModelSource.file("/fake/${it.repo}.gguf") }, scope)
                host.use(key, LoadConfig())
                try {
                    test(fake, host)
                } finally {
                    host.release()
                    scope.cancel()
                }
            }
        }
}
