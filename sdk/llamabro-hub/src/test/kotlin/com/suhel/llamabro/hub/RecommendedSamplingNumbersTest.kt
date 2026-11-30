package com.suhel.llamabro.hub

import com.suhel.llamabro.chat.Sampling
import com.suhel.llamabro.hub.SearchFixtures.ENDPOINT
import com.suhel.llamabro.hub.SearchFixtures.ScriptedTransport
import com.suhel.llamabro.hub.SearchFixtures.hub
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** The numbers in a model's recommended sampling (D68, D79): read as they are, except those that are no value. */
class RecommendedSamplingNumbersTest {
    /** What the hub reads from a GGUF whose header has [values]. */
    private suspend fun samplingInHeader(values: Map<String, Any>): Sampling? {
        val transport = ScriptedTransport()
        val header = values.mapKeys { (key, _) -> "general.sampling.$key" }
        transport.model("ggml-org/Odd-GGUF", "Odd-Q4_K_M.gguf", base = null, header = header)
        return hub(transport).recommendedSampling(HfModel("ggml-org/Odd-GGUF")).fromFile
    }

    /** What the hub reads from a base model whose `generation_config.json` is [config]. */
    private suspend fun samplingInConfig(config: String): Sampling? {
        val transport = ScriptedTransport()
        transport.model("unsloth/Odd-GGUF", "Odd-Q4_K_M.gguf", base = "someone/Odd")
        transport.json("${ENDPOINT}someone/Odd/resolve/main/generation_config.json", config)
        return hub(transport).recommendedSampling(HfModel("unsloth/Odd-GGUF")).fromBaseModel
    }

    @Test fun aHeaderNumberThatIsNotFiniteIsNoValue() =
        runBlocking {
            for (bad in listOf(Double.NaN, Double.POSITIVE_INFINITY, Double.NEGATIVE_INFINITY, 1e39)) {
                val others = listOf("temp", "top_k", "min_p", "penalty_repeat").associateWith { bad }
                assertEquals("$bad", Sampling { topP = 0.995f }, samplingInHeader(others + ("top_p" to 0.995f)))
                assertNull("$bad", samplingInHeader(others))
            }
        }

    @Test fun aConfigNumberThatIsNotFiniteIsNoValue() =
        runBlocking {
            // Python's json writes the first three, and reads them back
            for (bad in listOf("NaN", "Infinity", "-Infinity", "1e39")) {
                val others =
                    listOf("temperature", "top_k", "min_p", "repetition_penalty", "presence_penalty")
                        .joinToString { "\"$it\": $bad" }
                assertEquals(bad, Sampling { topP = 0.995f }, samplingInConfig("""{$others, "top_p": 0.995}"""))
                assertNull(bad, samplingInConfig("{$others}"))
            }
        }

    @Test fun aTopKOutsideAnIntIsNoValue() =
        runBlocking {
            for (topK in listOf(Int.MAX_VALUE + 1L, Int.MIN_VALUE - 1L)) {
                assertNull("$topK", samplingInHeader(mapOf("top_k" to topK)))
                assertNull("$topK", samplingInConfig("""{"top_k": $topK}"""))
            }
        }

    @Test fun unusualFiniteValuesAreReadAsTheyAre() =
        runBlocking {
            for (k in listOf(0, -1, 200, Int.MAX_VALUE, Int.MIN_VALUE)) {
                val expected =
                    Sampling {
                        temperature = 0.001f
                        topK = k
                        topP = 0.995f
                    }
                assertEquals(expected, samplingInHeader(mapOf("temp" to 0.001f, "top_k" to k, "top_p" to 0.995f)))
                assertEquals(expected, samplingInConfig("""{"temperature": 0.001, "top_k": $k, "top_p": 0.995}"""))
            }
        }
}
