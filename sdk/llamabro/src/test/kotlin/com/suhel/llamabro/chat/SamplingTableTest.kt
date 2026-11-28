package com.suhel.llamabro.chat

import com.suhel.llamabro.internal.ChatJson
import kotlinx.serialization.json.JsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Test

/** The typed fields and their one table (D211). */
class SamplingTableTest {
    @Test
    fun `a fully populated Sampling sends the same wire JSON as before the table`() {
        // captured from the map-backed Sampling, before D211
        val before =
            """{"temperature":0.7,"top_k":40,"top_p":0.9,"min_p":0.05,"presence_penalty":0.1,""" +
                """"frequency_penalty":0.2,""" +
                """"repeat_penalty":1.1,"repeat_last_n":64,"seed":1234567890123,"samplers":["top_k","top_p"],""" +
                """"max_tokens":256,"top_n_sigma":1.5,"xtc_probability":0.3,"xtc_threshold":0.1,"typical_p":0.95,""" +
                """"dynatemp_range":0.5,"dynatemp_exponent":1.5,"dry_multiplier":0.8,"dry_base":1.75,""" +
                """"dry_allowed_length":2,"dry_penalty_last_n":128,"dry_sequence_breakers":["\n",":"],"mirostat":2,""" +
                """"mirostat_tau":5.0,"mirostat_eta":0.1,"adaptive_target":0.6,"adaptive_decay":0.9,"min_keep":1,""" +
                """"logit_bias":{"15043":-2.5,"2":false},"ignore_eos":true,"backend_sampling":false}"""
        assertEquals(before, ChatJson.options(RequestOptions { sampling = full() }).toString())
    }

    @Test
    fun `every table entry round-trips through options and parseOptions`() {
        val s = full()
        val parsed = ChatJson.parseOptions(ChatJson.options(RequestOptions { sampling = s }), null).sampling
        assertEquals(s, parsed)
        assertEquals(s.hashCode(), parsed.hashCode())
        for (f in Sampling.FIELDS) {
            assertEquals(f.wire, f.read.get(s), f.read.get(parsed))
            val only = Sampling.Default.copy { f.copy(s, this) }
            val back = ChatJson.parseOptions(ChatJson.options(RequestOptions { sampling = only }), null).sampling
            assertEquals(f.wire, only, back)
            assertNotEquals(f.wire, Sampling.Default, only)
        }
    }

    @Test
    fun `the table covers every public property of Sampling and nothing else`() {
        val getters =
            Sampling::class.java.declaredMethods
                .filter { it.parameterCount == 0 && it.name.startsWith("get") && !it.name.startsWith("getClass") }
                .map { it.name.removePrefix("get").replaceFirstChar { c -> c.lowercase() } }
                .toSet()
        assertEquals(getters, Sampling.FIELDS.map { it.read.name }.toSet())
        assertEquals(Sampling.FIELDS.size, Sampling.wireNames.size)
    }

    @Test
    fun `toString lists the set fields by their Kotlin names`() {
        assertEquals(
            "Sampling(temperature=0.2, topK=40)",
            Sampling {
                temperature = 0.2f
                topK = 40
            }.toString(),
        )
        assertEquals("Sampling()", Sampling.Default.toString())
    }

    @Test
    fun `copy keeps, changes and clears fields, and lists are copied on set`() {
        val list = mutableListOf("top_k")
        val a =
            Sampling {
                topK = 40
                samplers = list
            }
        list += "top_p"
        assertEquals(listOf("top_k"), a.samplers)
        val b =
            a.copy {
                topK = null
                temperature = 0.1f
            }
        assertNull(b.topK)
        assertEquals(listOf("top_k"), b.samplers)
        assertEquals(0.1f, b.temperature)
        assertEquals(40, a.topK)
    }

    @Test
    fun `logitBias rejects NaN and positive infinity`() {
        assertThrows(IllegalArgumentException::class.java) { Sampling { logitBias = mapOf("1" to Float.NaN) } }
        assertThrows(IllegalArgumentException::class.java) {
            Sampling { logitBias = mapOf("1" to Float.POSITIVE_INFINITY) }
        }
    }

    @Test
    fun `an absent field stays out of the body`() {
        assertEquals(JsonObject(emptyMap()), ChatJson.options(RequestOptions { sampling = Sampling.Default }))
    }

    private fun full() =
        Sampling {
            temperature = 0.7f
            topK = 40
            topP = 0.9f
            minP = 0.05f
            presencePenalty = 0.1f
            frequencyPenalty = 0.2f
            repeatPenalty = 1.1f
            repeatLastN = 64
            seed = 1234567890123L
            samplers = listOf("top_k", "top_p")
            maxTokens = 256
            topNSigma = 1.5f
            xtcProbability = 0.3f
            xtcThreshold = 0.1f
            typicalP = 0.95f
            dynatempRange = 0.5f
            dynatempExponent = 1.5f
            dryMultiplier = 0.8f
            dryBase = 1.75f
            dryAllowedLength = 2
            dryPenaltyLastN = 128
            drySequenceBreakers = listOf("\n", ":")
            mirostat = 2
            mirostatTau = 5.0f
            mirostatEta = 0.1f
            adaptiveTarget = 0.6f
            adaptiveDecay = 0.9f
            minKeep = 1
            logitBias = mapOf("15043" to -2.5f, "2" to Float.NEGATIVE_INFINITY)
            ignoreEos = true
            backendSampling = false
        }
}
