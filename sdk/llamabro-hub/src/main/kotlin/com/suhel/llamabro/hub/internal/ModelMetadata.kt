package com.suhel.llamabro.hub.internal

import com.suhel.llamabro.LogLevel
import com.suhel.llamabro.Logger
import com.suhel.llamabro.chat.Sampling
import com.suhel.llamabro.hub.HubException
import com.suhel.llamabro.hub.HubFile
import com.suhel.llamabro.hub.HubPlan
import com.suhel.llamabro.hub.ModelCapabilities
import com.suhel.llamabro.hub.spi.Transport
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.doubleOrNull
import java.io.File
import java.io.InputStream
import java.io.RandomAccessFile
import java.nio.channels.FileChannel
import java.util.UUID

/** The tag prefix by which the Hub names the original a repo is a quantized upload of (F146). */
internal const val QUANTIZED_TAG = "base_model:quantized:"

/** F146: only `base_model:quantized:X` names a re-upload's original; `finetune:`, `merge:` etc. don't. */
internal fun quantizedBase(tags: List<String>): String? =
    tags.firstOrNull { it.startsWith(QUANTIZED_TAG) }?.removePrefix(QUANTIZED_TAG)?.takeIf(::isValidRepoId)

/**
 * What a model says about itself, for [com.suhel.llamabro.hub.LlamaBroHub]: its original (D68), recommended sampling
 * from the Hub or a GGUF header, what its headers say it can do (D155), and its model card. Every request goes through
 * the hub's transport, which sends the token only to the endpoint's own host and drops it on a redirect elsewhere
 * (F82).
 */
internal class ModelMetadata(endpoint: String, private val layout: CacheLayout, private val logger: Logger?) {
    private val endpoint = withTrailingSlash(endpoint)

    /**
     * The original [repo] is a quantized upload of (its `base_model:quantized:` tag), or null when it has none.
     * A refusal is thrown: the caller decides what it means.
     */
    suspend fun baseModelOf(transport: Transport, repo: String): String? {
        require(isValidRepoId(repo)) { "invalid HF repo id: $repo" }
        val info =
            getJson(transport, "${endpoint}api/models/$repo", repo).json as? JsonObject ?: throw invalidAnswer(repo)
        return quantizedBase(info.tags())
    }

    /**
     * [base]'s `generation_config.json` as sampling (D68), or null when the file is missing, holds no sampling values,
     * or is gated and the token (if any) can't read it: a missing recommendation, not an error (F146).
     */
    @Suppress("InstanceOfCheckForException") // a boundary that classifies what it caught
    suspend fun fromBaseModel(transport: Transport, base: String): Sampling? {
        val config =
            try {
                getJson(transport, "$endpoint$base/resolve/main/generation_config.json", base).json as? JsonObject
            } catch (
                // a gated or missing base model means no values, not a failure; anything else is thrown on
                absent: HubException,
            ) {
                if (absent !is HubException.Unauthorized && absent !is HubException.NotFound) throw absent
                logger?.log(
                    LogLevel.Debug,
                    "recommendedSampling: no generation_config.json from $base: ${absent.message}",
                )
                null
            } ?: return null
        return samplingOf(config)
    }

    /** A GGUF's `general.sampling.*` (F17) from a file on the phone: no request at all (D79). */
    fun fromLocalFile(file: File): Sampling? = samplingOf(header(file) { it.startsWith(GGUF_SAMPLING) })

    /**
     * [model]'s chat template and, from [projector] (null when none is installed), whether it takes images and audio
     * (D155): headers mapped read-only, no request. Throws [IllegalArgumentException] on a header that isn't GGUF.
     */
    fun capabilitiesOf(model: File, projector: File?): ModelCapabilities {
        val template = header(model) { it == CHAT_TEMPLATE }[CHAT_TEMPLATE] as? String
        val clip = projector?.let { header(it) { key -> key == HAS_VISION || key == HAS_AUDIO } }.orEmpty()
        return ModelCapabilities(template, clip[HAS_VISION] == true, clip[HAS_AUDIO] == true)
    }

    private fun header(file: File, wanted: (String) -> Boolean): Map<String, Any> =
        RandomAccessFile(file, "r").use { raf ->
            val bytes = raf.channel.map(FileChannel.MapMode.READ_ONLY, 0, minOf(raf.length(), HEADER_LIMIT_BYTES))
            GgufHeader.metadata(bytes, wanted)
        }

    /**
     * A GGUF's `general.sampling.*` (F17) read with the hub's bounded range requests into a stub that goes when this
     * returns, also on failure or cancellation. A refusal is thrown.
     */
    suspend fun fromRemoteFile(transport: Transport, plan: HubPlan): Sampling? {
        val file = plan.files.firstOrNull { it.role == HubFile.Role.Model } ?: return null
        val folder = layout.samplingDir(UUID.randomUUID().toString())
        try {
            val stub = File(folder, "header.gguf")
            val header = HeaderFetch(endpoint, transport).fetch(file, stub)
            return RandomAccessFile(stub, "r").use { raf ->
                val bytes = raf.channel.map(FileChannel.MapMode.READ_ONLY, 0, header.dataOffset)
                samplingOf(GgufHeader.metadata(bytes) { it.startsWith(GGUF_SAMPLING) })
            }
        } finally {
            withContext(NonCancellable + Dispatchers.IO) {
                folder.deleteRecursively()
                folder.parentFile?.delete() // the shared parent, once no other read uses it
            }
        }
    }

    /**
     * [repo]'s `README.md` at `main` without its front matter, or null when it has none. At most [README_LIMIT_BYTES]
     * are read, so a huge card is cut short instead of failing. A refusal is thrown.
     */
    suspend fun modelCard(transport: Transport, repo: String): String? {
        require(isValidRepoId(repo)) { "invalid HF repo id: $repo" }
        val text =
            withContext(Dispatchers.IO) {
                transport.open("GET", "$endpoint$repo/resolve/main/README.md").use { response ->
                    if (response.status == HttpStatus.NOT_FOUND) return@use null
                    if (response.status != HttpStatus.OK) throw requestFailure(response, repo)
                    val bytes = response.body?.readAtMost(README_LIMIT_BYTES) ?: ByteArray(0)
                    String(bytes, Charsets.UTF_8)
                }
            }
        return text?.let(::withoutFrontMatter)
    }

    internal companion object {
        private const val README_LIMIT_BYTES = 512 * 1024
        private const val FRONT_MATTER_FENCE = "---"
        private const val CHAT_TEMPLATE = "tokenizer.chat_template"
        private const val HAS_VISION = "clip.has_vision_encoder"
        private const val HAS_AUDIO = "clip.has_audio_encoder"
        private const val HEADER_LIMIT_BYTES = 256L shl 20 // HeaderFetch's bound on a GGUF header
        private const val GGUF_SAMPLING = "general.sampling."

        /** [card] minus a leading `---` block (to the next line that is exactly `---`) and the blank lines after it. */
        private fun withoutFrontMatter(card: String): String {
            val lines = card.split("\n")
            if (lines.first().trimEnd('\r') != FRONT_MATTER_FENCE) return card
            val close =
                lines.indices.drop(1).firstOrNull { lines[it].trimEnd('\r') == FRONT_MATTER_FENCE }
                    ?: return card
            return lines.drop(close + 1).dropWhile { it.isBlank() }.joinToString("\n")
        }

        /**
         * `generation_config.json` as llama-server's fields (D68): `do_sample: false` is greedy (temperature 0, which
         * llama.cpp samples greedily); otherwise each field present maps by name, `repetition_penalty` to the repeat
         * penalty. Null when none is set. In transformers a missing `do_sample` also means greedy, but a config that
         * sets values without it means them to be used, so they are mapped as given (D68's wording).
         */
        private fun samplingOf(config: JsonObject): Sampling? {
            fun number(key: String): Double? = (config[key] as? JsonPrimitive)?.takeIf { !it.isString }?.doubleOrNull
            if ((config["do_sample"] as? JsonPrimitive)?.booleanOrNull == false) return Sampling { temperature = 0f }
            val sampling =
                Sampling {
                    temperature = number("temperature")?.finiteFloat()
                    topK = number("top_k")?.intInRange()
                    topP = number("top_p")?.finiteFloat()
                    minP = number("min_p")?.finiteFloat()
                    repeatPenalty = number("repetition_penalty")?.finiteFloat()
                    presencePenalty = number("presence_penalty")?.finiteFloat()
                }
            return sampling.takeIf { it != Sampling.Default }
        }

        /** A GGUF's `general.sampling.*` under upstream's names (`common/sampling.cpp`); `sequence` is not mapped. */
        private fun samplingOf(values: Map<String, Any>): Sampling? {
            fun number(key: String): Number? = values[GGUF_SAMPLING + key] as? Number
            val sampling =
                Sampling {
                    temperature = number("temp")?.finiteFloat()
                    topK = number("top_k")?.intInRange()
                    topP = number("top_p")?.finiteFloat()
                    minP = number("min_p")?.finiteFloat()
                    xtcProbability = number("xtc_probability")?.finiteFloat()
                    xtcThreshold = number("xtc_threshold")?.finiteFloat()
                    repeatLastN = number("penalty_last_n")?.intInRange()
                    repeatPenalty = number("penalty_repeat")?.finiteFloat()
                    mirostat = number("mirostat")?.intInRange()
                    mirostatTau = number("mirostat_tau")?.finiteFloat()
                    mirostatEta = number("mirostat_eta")?.finiteFloat()
                }
            return sampling.takeIf { it != Sampling.Default }
        }
    }
}

/** As llama.cpp's float, or null when that isn't finite (NaN, 1e39): it could be neither shown nor sent as JSON. */
private fun Number.finiteFloat(): Float? = toFloat().takeIf { it.isFinite() }

/** As an Int, or null when it isn't a number one can hold: `toInt()` would make up another value for it. */
private fun Number.intInRange(): Int? =
    toDouble().takeIf { it in Int.MIN_VALUE.toDouble()..Int.MAX_VALUE.toDouble() }?.toInt()

/** The stream's first [limit] bytes, or all of it when it is shorter. `InputStream.readNBytes(int)` needs API 33. */
private fun InputStream.readAtMost(limit: Int): ByteArray {
    val buffer = ByteArray(limit)
    var filled = 0
    while (filled < limit) {
        val read = read(buffer, filled, limit - filled)
        if (read < 0) break
        filled += read
    }
    return buffer.copyOf(filled)
}
