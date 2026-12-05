package com.suhel.llamabro.demo.chat

import com.suhel.llamabro.chat.Sampling
import com.suhel.llamabro.demo.data.settings.CardSampling
import com.suhel.llamabro.demo.data.settings.Knob
import com.suhel.llamabro.demo.data.settings.Knobs
import com.suhel.llamabro.demo.models.Catalog
import com.suhel.llamabro.demo.text.english
import com.suhel.llamabro.hub.HfModel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** D60's layers: the chat over the model over the card over llama-server, and what a request carries. */
class SamplingSettingsTest {
    private val qwenSmall = Catalog.byRepo("unsloth/Qwen3.5-0.8B-GGUF")!!.sampling

    @Test fun theMostSpecificLayerWinsForEachValue() {
        val layers =
            SamplingLayers(
                card = qwenSmall,
                model = Knobs.of(Knob.Temperature to 0.5f, Knob.TopK to 30f),
                chat = Knobs.of(Knob.Temperature to 0.2f),
            )
        val v = layers.resolve(thinks = true)
        assertEquals(KnobValue(0.2f, KnobSource.Chat), v[Knob.Temperature])
        assertEquals(KnobValue(30f, KnobSource.Model), v[Knob.TopK])
        assertEquals(KnobValue(1.5f, KnobSource.Card), v[Knob.PresencePenalty])
    }

    @Test fun theCardsValuesFollowTheMode() {
        val layers = SamplingLayers(qwenSmall, Knobs.None)
        assertEquals(0.95f, layers.resolve(thinks = true).getValue(Knob.TopP).value)
        assertEquals(1f, layers.resolve(thinks = false).getValue(Knob.TopP).value)
        assertEquals(2f, layers.resolve(thinks = false).getValue(Knob.PresencePenalty).value)
    }

    @Test fun aValueNobodySetIsLlamaServersAndIsNotSent() {
        val layers = SamplingLayers(card = null, model = Knobs.of(Knob.MinP to 0.1f))
        val v = layers.resolve(thinks = false)
        assertEquals(KnobValue(0.8f, KnobSource.Server), v[Knob.Temperature])
        val sampling = layers.sampling(thinks = false, maxTokens = 2_048)
        // left out, so a model file's own general.sampling.* value still applies (F17)
        assertNull(sampling.temperature)
        assertEquals(0.1f, sampling.minP!!, 1e-6f)
        assertEquals(2_048, sampling.maxTokens)
    }

    @Test fun aRequestCarriesTheCardsValuesAndTheLengthLimit() {
        val s = SamplingLayers(qwenSmall, Knobs.None).sampling(thinks = true, maxTokens = 2_560)
        assertEquals(1f, s.temperature!!, 1e-6f)
        assertEquals(20, s.topK)
        assertEquals(1.5f, s.presencePenalty!!, 1e-6f)
        assertEquals(2_560, s.maxTokens)
    }

    @Test fun everyCatalogModelHasCardValues() {
        for (entry in Catalog.suggested) {
            assertTrue(entry.realName, !entry.sampling.thinking.isEmpty)
        }
    }

    @Test fun valuesSnapToTheirStepAndRange() {
        assertEquals(0.75f, Knob.Temperature.snap(0.76f), 1e-6f)
        assertEquals(2f, Knob.Temperature.snap(9f), 1e-6f)
        assertEquals(37f, Knob.TopK.snap(36.6f), 1e-6f)
        assertEquals("0.7", Knob.Temperature.format(Knob.Temperature.snap(0.7f)).english)
        assertEquals("20", Knob.TopK.format(20f).english)
        assertEquals("0", Knob.MinP.format(0f).english)
    }

    @Test fun aValueReadsAsTheNumberItIs() {
        assertEquals("0.001", Knob.Temperature.format(0.001f).english)
        assertEquals("0.995", Knob.TopP.format(0.995f).english)
        assertEquals("0.0000001", Knob.MinP.format(1e-7f).english)
        assertEquals("-0.5", Knob.PresencePenalty.format(-0.5f).english)
        assertEquals("0.93", Knob.Temperature.format(0.93f).english)
        assertEquals("1", Knob.TopP.format(1f).english)
        assertEquals("-1", Knob.TopK.format(-1f).english)
        assertEquals("200", Knob.TopK.format(200f).english)
    }

    @Test fun topKCanBeOffAndOffIsSentAsZero() {
        assertEquals("Off", Knob.TopK.format(0f).english)
        assertEquals("0", Knob.PresencePenalty.format(0f).english)
        assertEquals(0f, Knob.TopK.snap(0.4f))
        val own = Knobs.decode(Knobs.None.with(Knob.TopK, 0f).encode())
        assertEquals(0f, own[Knob.TopK])
        assertEquals(0, SamplingLayers(qwenSmall, own).sampling(thinks = true, maxTokens = null).topK)
        assertEquals(100f, Knobs.decode("top_k=101")[Knob.TopK])
    }

    @Test fun aStoredValueStaysExactWithinItsRange() {
        assertEquals(0.93f, Knobs.None.with(Knob.Temperature, 0.93f)[Knob.Temperature])
        assertEquals(0.93f, Knobs.decode("temperature=0.93")[Knob.Temperature])
        assertEquals(2f, Knobs.decode("temperature=9")[Knob.Temperature])
        assertEquals(37f, Knobs.decode("top_k=36.6")[Knob.TopK])
        // the 0.90000004 float steps add up to
        assertEquals(0.9f, Knob.TopP.exact(0.90000004f))
    }

    @Test fun storedValuesSurviveAndBadOnesAreSkipped() {
        val knobs = Knobs.of(Knob.Temperature to 0.7f, Knob.TopK to 20f)
        assertEquals(knobs, Knobs.decode(knobs.encode()))
        assertEquals(Knobs.of(Knob.TopP to 0.9f), Knobs.decode("top_p=0.9;nonsense;top_k=abc;mirostat=2"))
        assertEquals(Knobs.None, Knobs.decode(null))
    }

    @Test fun aStoredNumberThatIsNotFiniteIsSkippedAndTheModelsValueIsShownAndSent() {
        for (bad in listOf("NaN", "Infinity", "-Infinity", "1e39")) {
            val stored = Knobs.decode(Knob.entries.joinToString(";", postfix = ";top_p=0.9") { "${it.key}=$bad" })
            assertEquals(bad, Knobs.of(Knob.TopP to 0.9f), stored)
            val layers = SamplingLayers(CardSampling(Knobs.of(Knob.Temperature to 0.7f)), stored)
            assertEquals(
                listOf("0.7", "0.9", "40", "0.05", "0"),
                layers.resolve(thinks = false).map { (knob, shown) -> knob.format(shown.value).english },
            )
            val sent = layers.sampling(thinks = false, maxTokens = null)
            assertEquals(
                Sampling {
                    temperature = 0.7f
                    topP = 0.9f
                },
                sent,
            )
        }
    }

    @Test fun theReplyLimitIsTheAnswersShareAndTheThinkingBudget() {
        assertEquals(2_048, Thinking.replyTokens(null))
        assertEquals(2_048, Thinking.replyTokens(Think.Off))
        assertEquals(2_560, Thinking.replyTokens(Think.Quick))
        assertEquals(4_096, Thinking.replyTokens(Think.Balanced))
        assertEquals(8_192, Thinking.replyTokens(Think.Deep))
    }

    @Test fun anotherSizeOfACatalogModelUsesItsCard() {
        val other = HfModel.parse("unsloth/Qwen3.5-0.8B-GGUF:Q8_0")
        assertEquals(qwenSmall, Catalog.byRepo(other.repo)?.sampling)
    }
}
