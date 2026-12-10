package com.suhel.llamabro

import com.suhel.llamabro.chat.ChatEvent
import com.suhel.llamabro.chat.Content
import com.suhel.llamabro.internal.JniEngine
import com.suhel.llamabro.internal.LlamaBroRuntime
import kotlinx.coroutines.flow.filterIsInstance
import kotlinx.coroutines.flow.single
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File
import java.util.Base64
import kotlin.time.measureTimedValue

/**
 * A conversation's token count on the real core is what the turn then reports (F207), for words alone and with
 * pictures; [HostAudioTest] does the same for a clip. Run by sdk/scripts/check.sh's e2e step.
 */
class HostTokenCountTest {
    private fun picture(): ByteArray {
        val line = File("../native/tests/contract/t2.jsonl").readLines().first { "t2-14-image" in it }
        return Base64.getDecoder().decode(line.substringAfter("base64,").substringBefore("\""))
    }

    @Test
    fun aCountIsTheTurnsPromptTokens() =
        runBlocking {
            val lib = System.getProperty("llamabro.host.lib")
            val gguf = System.getProperty("llamabro.host.model")
            val mmproj = System.getProperty("llamabro.host.mmproj")
            assumeTrue(
                "host end-to-end runs from sdk/scripts/check.sh, with an image encoder",
                lib != null && gguf != null && mmproj != null,
            )
            val model =
                LlamaBro(LlamaBroRuntime(JniEngine, tempDir(), lib, LlamaBroConfig.Default))
                    .loadModel(ModelSource.file(gguf!!) { this.mmproj = mmproj }) {
                        contextSize = ContextSize.Fixed(HostTestSupport.CONTEXT)
                    }
            try {
                val picture = Content.Image(picture(), "image/png")
                for (pictures in listOf(0, 1, 3)) {
                    for (thinks in listOf(false, true)) {
                        val chat =
                            model.conversation("Be brief.") {
                                defaults {
                                    sampling { maxTokens = 1 }
                                    reasoning { enableThinking = thinks }
                                }
                                tool("clock", "The time", """{"type":"object","properties":{}}""") { "12:00" }
                            }
                        val media = Array<Content>(pictures) { picture }
                        val (counted, took) = measureTimedValue { chat.countTokens("Describe this.", *media) }
                        val done = chat.send("Describe this.", *media).filterIsInstance<ChatEvent.Done>().single()
                        println("F207 pictures=$pictures thinks=$thinks tokens=$counted took=$took")
                        assertEquals("$pictures pictures, thinking $thinks", done.usage!!.promptTokens, counted)
                    }
                }
            } finally {
                model.closeAndJoin()
            }
        }

    /**
     * The parts of a conversation's context on the real core (D274): the system prompt and the tools are counted by
     * the tokenizer, and with the messages they add up to what the turn measured.
     */
    @Test
    fun aBreakdownsPartsAddUpToWhatTheTurnMeasured() =
        runBlocking {
            val lib = System.getProperty("llamabro.host.lib")
            val gguf = System.getProperty("llamabro.host.model")
            assumeTrue("host end-to-end runs from sdk/scripts/check.sh", lib != null && gguf != null)
            val model =
                LlamaBro(LlamaBroRuntime(JniEngine, tempDir(), lib, LlamaBroConfig.Default))
                    .loadModel(ModelSource.file(gguf!!)) { contextSize = ContextSize.Fixed(HostTestSupport.CONTEXT) }
            try {
                val chat =
                    model.conversation("Be brief.") {
                        defaults {
                            sampling { maxTokens = 1 }
                            reasoning { enableThinking = false }
                        }
                        tool(
                            "get_weather",
                            "The weather in a city",
                            """{"type":"object","properties":{"city":{"type":"string"}},"required":["city"]}""",
                        ) { "sunny" }
                    }
                val (before, took) = measureTimedValue { chat.contextBreakdown() }
                assertTrue("$before", before.systemPrompt in 1..10 && before.tools > 10)
                assertEquals(0, before.messages)

                chat.send("Hello").filterIsInstance<ChatEvent.Done>().single()
                val after = chat.contextBreakdown()
                val usage = chat.contextUsage.value
                println("D274 before=$before counted in $took; after=$after usage=$usage")
                assertEquals(before.systemPrompt to before.tools, after.systemPrompt to after.tools)
                assertTrue("$after", after.messages > 0)
                assertEquals(usage.used, after.used)
                assertEquals(usage.size - usage.used, after.free)
            } finally {
                model.closeAndJoin()
            }
        }
}
