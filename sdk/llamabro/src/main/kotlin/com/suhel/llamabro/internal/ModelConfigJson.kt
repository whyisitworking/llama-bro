package com.suhel.llamabro.internal

import com.suhel.llamabro.ContextSize
import com.suhel.llamabro.FileSource
import com.suhel.llamabro.KvCacheType
import com.suhel.llamabro.ModelConfig
import com.suhel.llamabro.ModelSource
import com.suhel.llamabro.ModelTask
import com.suhel.llamabro.RemoteModelSource
import com.suhel.llamabro.Speculative
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObjectBuilder
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.io.File

private const val ALL_LAYERS = 999

/**
 * Checks the settings against [source]. A [RemoteModelSource] is checked again on the files its fetch returns
 * (D75), since only those say whether there is a draft.
 */
internal fun ModelConfig.requireRunnable(source: ModelSource) {
    when (source) {
        is FileSource -> {
            require(speculative !is Speculative.DFlash || source.draft != null) {
                "Speculative.DFlash needs ModelSource.file(path) { draft = … }"
            }
        }

        is RemoteModelSource -> {
            // nothing to check before the fetch: the load checks the files it returns
        }
    }
}

/**
 * The `lb_model_load` config (bridge/src/config.cpp), with the runtime's slot and media folders (D87).
 * [smallestContext] loads at the smallest context with no budget: the memory check said no, and the app chose to be
 * warned. [mmprojDevice] is upstream's `-mmdev`: "none" is the CPU, else a device name; absent follows the model's
 * device.
 */
internal fun ModelConfig.loadJson(
    slotsDir: File,
    mediaDir: File,
    source: ModelSource,
    devices: List<String>,
    memoryBudgetMib: Long?,
    mmprojDevice: String? = null,
    smallestContext: Boolean = false,
): String =
    buildJsonObject {
        requireRunnable(source)
        putDevices(devices)
        mmprojDevice?.let { put("mmproj_device", it) }
        putSource(this@loadJson, source)
        putContext(this@loadJson, memoryBudgetMib, smallestContext)
        putBatching(this@loadJson, slotsDir.path + "/")
        // llama-server's media root: path attachments reach it as `file://` links made there (D84, F157)
        put("media_dir", mediaDir.path + "/")
        putTask(this@loadJson)
        putLoraAdapters(this@loadJson)
        putSpeculative(this@loadJson)
    }.toString()

/** Always explicit (F32): [] is CPU only; one device takes every layer (upstream's `-dev X -ngl 99`). */
private fun JsonObjectBuilder.putDevices(devices: List<String>) {
    put("devices", JsonArray(devices.map { JsonPrimitive(it) }))
    if (devices.isNotEmpty()) put("n_gpu_layers", ALL_LAYERS)
}

private fun JsonObjectBuilder.putSource(config: ModelConfig, source: ModelSource) {
    // requireRunnable let only local files and remote sources through, and a remote one is fetched first (D75)
    check(source is FileSource) { "a ModelSource must be resolved to local files before it loads" }
    put("model_path", source.path)
    source.mmproj?.let { put("mmproj_path", it) }
    if (config.speculative is Speculative.DFlash) source.draft?.let { put("draft_path", it) }
}

private fun JsonObjectBuilder.putContext(config: ModelConfig, memoryBudgetMib: Long?, smallestContext: Boolean) {
    when (val c = config.contextSize) {
        ContextSize.Auto, is ContextSize.UpTo -> {
            if (smallestContext) {
                put("n_ctx", ContextSize.smallest(c))
                return
            }
            put("n_ctx", "auto")
            put("n_ctx_cap", if (c is ContextSize.UpTo) c.maxTokens else ContextSize.AUTO_CEILING)
            // without a budget (no memory figures, e.g. FakeLlamaBro) the native side uses min(ceiling, trained)
            memoryBudgetMib?.let { put("memory_budget_mib", it) }
        }

        is ContextSize.Fixed -> put("n_ctx", c.tokens)
    }
}

private fun JsonObjectBuilder.putBatching(config: ModelConfig, slotSavePath: String) {
    config.threads?.let { put("n_threads", it) }
    config.seed?.let { put("seed", it) }
    put("n_batch", config.batchSize)
    put("n_ubatch", config.microBatchSize)
    put("n_parallel", config.parallelSlots)
    put("cache_ram_mib", config.ramCacheMib)
    put("n_ctx_checkpoints", config.checkpointsPerSlot)
    put("slot_save_path", slotSavePath)
    if (config.kvCacheType != KvCacheType.F16) put("kv_cache_type", config.kvCacheType.nativeName)
    // upstream's default (true) sends nothing
    if (!config.chatInputSpecial) put("chat_input_special", false)
}

private fun JsonObjectBuilder.putTask(config: ModelConfig) {
    when (val t = config.task) {
        ModelTask.Generate -> Unit

        is ModelTask.Embedding -> {
            put("embeddings", true)
            t.pooling.nativeName?.let { put("pooling", it) }
        }

        ModelTask.Rerank -> put("reranking", true)
    }
}

private fun JsonObjectBuilder.putLoraAdapters(config: ModelConfig) {
    if (config.loraAdapters.isEmpty()) return
    put(
        "lora",
        JsonArray(
            config.loraAdapters.map { a ->
                buildJsonObject {
                    put("path", a.path)
                    put("scale", a.scale)
                }
            },
        ),
    )
}

/** Off sends no setting: upstream's plain decoding (F67). */
private fun JsonObjectBuilder.putSpeculative(config: ModelConfig) {
    when (val s = config.speculative) {
        Speculative.Off -> Unit

        is Speculative.Mtp -> put("speculative", speculation("mtp") { put("n_max", s.draftMax) })

        is Speculative.Ngram ->
            put(
                "speculative",
                speculation("ngram") { s.then?.let { put("mtp_n_max", it.draftMax) } },
            )

        is Speculative.DFlash -> put("speculative", speculation("dflash") { put("n_max", s.draftMax) })
    }
}

private fun speculation(type: String, extra: JsonObjectBuilder.() -> Unit) =
    buildJsonObject {
        put("type", type)
        extra()
    }
