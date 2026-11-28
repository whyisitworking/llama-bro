package com.suhel.llamabro.chat

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.float
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long
import kotlin.reflect.KMutableProperty1
import kotlin.reflect.KProperty1

/**
 * Per-request sampling: every sampling field of llama-server's completion schema
 * (`tools/server/server-schema.cpp`, `make_llama_cmpl_schema`), under llama-server's names in camelCase.
 * Unset (null) = the GGUF's `general.sampling.*` default, else llama-server's
 * ([D18](https://github.com/whyisitworking/llama-bro/blob/main/docs/decisions.md#d18),
 * [F17](https://github.com/whyisitworking/llama-bro/blob/main/docs/research/findings.md#f17)).
 *
 * Build one with `Sampling { temperature = 0.2f }`; change one with [copy]. Fields not listed here (for example
 * `n_probs`) go through `RequestOptions.extra`
 * ([D211](https://github.com/whyisitworking/llama-bro/blob/main/docs/decisions.md#d211)).
 */
public class Sampling internal constructor(b: Builder) {
    public val temperature: Float? = b.temperature
    public val topK: Int? = b.topK
    public val topP: Float? = b.topP
    public val minP: Float? = b.minP
    public val presencePenalty: Float? = b.presencePenalty
    public val frequencyPenalty: Float? = b.frequencyPenalty
    public val repeatPenalty: Float? = b.repeatPenalty

    /**
     * Must be ≥ 0 per request
     * ([F14](https://github.com/whyisitworking/llama-bro/blob/main/docs/research/findings.md#f14)); to cover the whole
     * context, pass the context size.
     */
    public val repeatLastN: Int? = b.repeatLastN
    public val seed: Long? = b.seed

    /**
     * The sampler chain order, e.g. `listOf("top_k", "top_p", "min_p", "temperature")`
     * ([F15](https://github.com/whyisitworking/llama-bro/blob/main/docs/research/findings.md#f15)).
     */
    public val samplers: List<String>? = b.samplers

    /** `max_tokens` (llama-server's `n_predict`); null = until the model stops or the context is full. */
    public val maxTokens: Int? = b.maxTokens
    public val topNSigma: Float? = b.topNSigma
    public val xtcProbability: Float? = b.xtcProbability
    public val xtcThreshold: Float? = b.xtcThreshold
    public val typicalP: Float? = b.typicalP
    public val dynatempRange: Float? = b.dynatempRange
    public val dynatempExponent: Float? = b.dynatempExponent
    public val dryMultiplier: Float? = b.dryMultiplier
    public val dryBase: Float? = b.dryBase
    public val dryAllowedLength: Int? = b.dryAllowedLength
    public val dryPenaltyLastN: Int? = b.dryPenaltyLastN
    public val drySequenceBreakers: List<String>? = b.drySequenceBreakers

    /** 0 = off, 1 = Mirostat, 2 = Mirostat 2.0. */
    public val mirostat: Int? = b.mirostat
    public val mirostatTau: Float? = b.mirostatTau
    public val mirostatEta: Float? = b.mirostatEta
    public val adaptiveTarget: Float? = b.adaptiveTarget
    public val adaptiveDecay: Float? = b.adaptiveDecay
    public val minKeep: Int? = b.minKeep

    /**
     * llama-server's object form: each key is a token id (`"15043"`) or text, which the server tokenizes; each value
     * a bias. [Float.NEGATIVE_INFINITY] bans the token (sent as `false`).
     */
    public val logitBias: Map<String, Float>? = b.logitBias
    public val ignoreEos: Boolean? = b.ignoreEos
    public val backendSampling: Boolean? = b.backendSampling

    /** A copy with [configure] applied on top of this one's values. */
    public fun copy(configure: Builder.() -> Unit): Sampling = Builder(this).apply(configure).build()

    override fun equals(other: Any?): Boolean = other is Sampling && FIELDS.all { it.sameIn(this, other) }

    override fun hashCode(): Int = FIELDS.fold(0) { h, f -> 31 * h + (f.read.get(this)?.hashCode() ?: 0) }

    override fun toString(): String =
        FIELDS
            .mapNotNull { f -> f.read.get(this)?.let { "${f.read.name}=$it" } }
            .joinToString(", ", "Sampling(", ")")

    /** Mutable scope of `Sampling { }` and [copy]; null clears a field. */
    public class Builder internal constructor() {
        public var temperature: Float? = null
        public var topK: Int? = null
        public var topP: Float? = null
        public var minP: Float? = null
        public var presencePenalty: Float? = null
        public var frequencyPenalty: Float? = null
        public var repeatPenalty: Float? = null
        public var repeatLastN: Int? = null
        public var seed: Long? = null
        public var samplers: List<String>? = null
            set(value) {
                field = value?.toList()
            }
        public var maxTokens: Int? = null
        public var topNSigma: Float? = null
        public var xtcProbability: Float? = null
        public var xtcThreshold: Float? = null
        public var typicalP: Float? = null
        public var dynatempRange: Float? = null
        public var dynatempExponent: Float? = null
        public var dryMultiplier: Float? = null
        public var dryBase: Float? = null
        public var dryAllowedLength: Int? = null
        public var dryPenaltyLastN: Int? = null
        public var drySequenceBreakers: List<String>? = null
            set(value) {
                field = value?.toList()
            }
        public var mirostat: Int? = null
        public var mirostatTau: Float? = null
        public var mirostatEta: Float? = null
        public var adaptiveTarget: Float? = null
        public var adaptiveDecay: Float? = null
        public var minKeep: Int? = null

        /** See [Sampling.logitBias]. NaN and +infinity are rejected: JSON can't carry them. */
        public var logitBias: Map<String, Float>? = null
            set(value) {
                value?.forEach { (k, v) ->
                    require(
                        !v.isNaN() && v != Float.POSITIVE_INFINITY,
                    ) { "logitBias[$k] must be finite or -infinity, was $v" }
                }
                field = value?.toMap()
            }
        public var ignoreEos: Boolean? = null
        public var backendSampling: Boolean? = null

        internal constructor(from: Sampling) : this() {
            FIELDS.forEach { it.copy(from, this) }
        }

        internal fun build(): Sampling = Sampling(this)
    }

    public companion object {
        /** No field set: every value is the model's or llama-server's default. */
        public val Default: Sampling = Sampling(Builder())

        /** The one table, in wire order so request bodies match the golden ones byte for byte (D211). */
        internal val FIELDS: List<Field<*>> =
            listOf(
                Field("temperature", Sampling::temperature, Builder::temperature, Codec.Float),
                Field("top_k", Sampling::topK, Builder::topK, Codec.Int),
                Field("top_p", Sampling::topP, Builder::topP, Codec.Float),
                Field("min_p", Sampling::minP, Builder::minP, Codec.Float),
                Field("presence_penalty", Sampling::presencePenalty, Builder::presencePenalty, Codec.Float),
                Field("frequency_penalty", Sampling::frequencyPenalty, Builder::frequencyPenalty, Codec.Float),
                Field("repeat_penalty", Sampling::repeatPenalty, Builder::repeatPenalty, Codec.Float),
                Field("repeat_last_n", Sampling::repeatLastN, Builder::repeatLastN, Codec.Int),
                Field("seed", Sampling::seed, Builder::seed, Codec.Long),
                Field("samplers", Sampling::samplers, Builder::samplers, Codec.Strings),
                Field("max_tokens", Sampling::maxTokens, Builder::maxTokens, Codec.Int),
                Field("top_n_sigma", Sampling::topNSigma, Builder::topNSigma, Codec.Float),
                Field("xtc_probability", Sampling::xtcProbability, Builder::xtcProbability, Codec.Float),
                Field("xtc_threshold", Sampling::xtcThreshold, Builder::xtcThreshold, Codec.Float),
                Field("typical_p", Sampling::typicalP, Builder::typicalP, Codec.Float),
                Field("dynatemp_range", Sampling::dynatempRange, Builder::dynatempRange, Codec.Float),
                Field("dynatemp_exponent", Sampling::dynatempExponent, Builder::dynatempExponent, Codec.Float),
                Field("dry_multiplier", Sampling::dryMultiplier, Builder::dryMultiplier, Codec.Float),
                Field("dry_base", Sampling::dryBase, Builder::dryBase, Codec.Float),
                Field("dry_allowed_length", Sampling::dryAllowedLength, Builder::dryAllowedLength, Codec.Int),
                Field("dry_penalty_last_n", Sampling::dryPenaltyLastN, Builder::dryPenaltyLastN, Codec.Int),
                Field(
                    "dry_sequence_breakers",
                    Sampling::drySequenceBreakers,
                    Builder::drySequenceBreakers,
                    Codec.Strings,
                ),
                Field("mirostat", Sampling::mirostat, Builder::mirostat, Codec.Int),
                Field("mirostat_tau", Sampling::mirostatTau, Builder::mirostatTau, Codec.Float),
                Field("mirostat_eta", Sampling::mirostatEta, Builder::mirostatEta, Codec.Float),
                Field("adaptive_target", Sampling::adaptiveTarget, Builder::adaptiveTarget, Codec.Float),
                Field("adaptive_decay", Sampling::adaptiveDecay, Builder::adaptiveDecay, Codec.Float),
                Field("min_keep", Sampling::minKeep, Builder::minKeep, Codec.Int),
                Field("logit_bias", Sampling::logitBias, Builder::logitBias, Codec.Bias),
                Field("ignore_eos", Sampling::ignoreEos, Builder::ignoreEos, Codec.Bool),
                Field("backend_sampling", Sampling::backendSampling, Builder::backendSampling, Codec.Bool),
            )

        internal val wireNames: Set<String> = FIELDS.map { it.wire }.toSet()
    }

    /** One field: its wire name, the getter, the builder's property and the JSON form, all of one type `T`. */
    internal class Field<T : Any>(
        val wire: String,
        val read: KProperty1<Sampling, T?>,
        private val write: KMutableProperty1<Builder, T?>,
        private val codec: Codec<T>,
    ) {
        fun encode(from: Sampling): JsonElement? = read.get(from)?.let(codec.encode)

        fun decode(o: JsonObject, into: Builder) {
            o[wire]?.let { write.set(into, codec.decode(it)) }
        }

        fun copy(from: Sampling, into: Builder) = write.set(into, read.get(from))

        fun sameIn(a: Sampling, b: Sampling): Boolean = read.get(a) == read.get(b)
    }

    /** The JSON form of one field type, as llama-server reads it. */
    internal class Codec<T : Any>(val encode: (T) -> JsonElement, val decode: (JsonElement) -> T) {
        companion object {
            val Float = Codec<Float>({ JsonPrimitive(it) }, { it.jsonPrimitive.float })
            val Int = Codec<Int>({ JsonPrimitive(it) }, { it.jsonPrimitive.int })
            val Long = Codec<Long>({ JsonPrimitive(it) }, { it.jsonPrimitive.long })
            val Bool = Codec<Boolean>({ JsonPrimitive(it) }, { it.jsonPrimitive.boolean })
            val Strings =
                Codec<List<String>>(
                    { list -> JsonArray(list.map { JsonPrimitive(it) }) },
                    { e -> e.jsonArray.map { it.jsonPrimitive.content } },
                )

            // -infinity is a ban, which llama-server reads as `false` (server-schema.cpp parse_bias)
            val Bias =
                Codec<Map<String, Float>>(
                    { m ->
                        JsonObject(
                            m.mapValues { (_, b) ->
                                if (b == kotlin.Float.NEGATIVE_INFINITY) JsonPrimitive(false) else JsonPrimitive(b)
                            },
                        )
                    },
                    { e ->
                        e.jsonObject.mapValues { (_, v) ->
                            v.jsonPrimitive.booleanOrNull?.let { kotlin.Float.NEGATIVE_INFINITY }
                                ?: v.jsonPrimitive.float
                        }
                    },
                )
        }
    }
}

/** `Sampling { temperature = 0.2f; topK = 40 }`. */
public fun Sampling(configure: Sampling.Builder.() -> Unit): Sampling = Sampling.Default.copy(configure)
