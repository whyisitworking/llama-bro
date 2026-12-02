package com.suhel.llamabro.demo.models

import kotlinx.serialization.Serializable

enum class SizeTier { Smaller, Recommended, Best }

/**
 * One model file in a repo: [quant] is the tag in its name as the hub names it (`Q4_K_M`, `Q4_K_XL`, `BF16`), [bytes]
 * all its shards, [encoderBytes] the encoder (mmproj) the hub fetches with it, 0 for none. The hub's tag drops
 * Unsloth's `UD-` prefix (upstream's tag rule), so `UD-` is optional below.
 */
@Serializable
data class RepoFile(val path: String, val quant: String, val bytes: Long, val encoderBytes: Long = 0) {
    /** False for an encoder (mmproj), which goes with a model and is never one to pick. */
    val isModel: Boolean get() = !path.substringAfterLast('/').contains("mmproj", ignoreCase = true)
}

/** The three sizes the sheet's Basic view offers. */
object Sizes {
    fun tiers(files: List<RepoFile>): Map<SizeTier, RepoFile> {
        val models = files.filter { it.isModel }
        val recommended =
            models.firstOrNull { it.quant == "Q4_K_M" }
                ?: models.firstOrNull { it.quant.removePrefix("UD-") == "Q4_K_XL" }
                ?: models.filter { it.quant.startsWith("Q4_") }.maxByOrNull { it.bytes }
        val smaller = recommended?.let { smallerThan(models, it) }
        val best =
            (
                models.firstOrNull { it.quant == "Q8_0" }
                    ?: models.firstOrNull { it.quant == "Q6_K" }
                    ?: models.maxByOrNull { it.bytes }
            )?.takeIf { it.path != recommended?.path }
        return buildMap {
            smaller?.let { put(SizeTier.Smaller, it) }
            recommended?.let { put(SizeTier.Recommended, it) }
            best?.let { put(SizeTier.Best, it) }
        }
    }

    /** The largest file under 75% of Recommended's size, preferring `Q3_K_M`, then `IQ3_*`. */
    private fun smallerThan(models: List<RepoFile>, recommended: RepoFile): RepoFile? {
        val candidates = models.filter { it.bytes * 4 < recommended.bytes * 3 }
        return candidates.firstOrNull { it.quant == "Q3_K_M" }
            ?: candidates.filter { it.quant.removePrefix("UD-").startsWith("IQ3_") }.maxByOrNull { it.bytes }
            ?: candidates.maxByOrNull { it.bytes }
    }
}
