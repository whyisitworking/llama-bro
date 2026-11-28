package com.suhel.llamabro.hub.internal

import com.suhel.llamabro.hub.GgufSummary
import com.suhel.llamabro.hub.HfModel
import com.suhel.llamabro.hub.Quantization
import com.suhel.llamabro.hub.RepoFiles
import com.suhel.llamabro.hub.SearchCursor
import com.suhel.llamabro.hub.SearchOptions
import com.suhel.llamabro.hub.SearchPage
import com.suhel.llamabro.hub.SearchRepo
import com.suhel.llamabro.hub.SearchResult
import com.suhel.llamabro.hub.SearchSort
import com.suhel.llamabro.hub.spi.Transport
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.longOrNull
import java.net.URL
import java.net.URLEncoder

/**
 * Search and a repo's files for [com.suhel.llamabro.hub.LlamaBroHub] (D68), ported from the demo's search with its
 * grouping fixed (F146). Every request goes through the hub's transport, which sends the token only to the endpoint's
 * own host and drops it on a redirect elsewhere (F82).
 */
internal class HubSearch(endpoint: String) {
    private val endpoint = withTrailingSlash(endpoint)
    private val origin = URL(this.endpoint)

    private fun checkRanges(options: SearchOptions) {
        require(options.limit in 1..MAX_LIMIT) { "limit must be 1 to $MAX_LIMIT, was ${options.limit}" }
        val min = options.minParameters
        val max = options.maxParameters
        require(min == null || min >= 0) { "minParameters must not be negative, was $min" }
        require(max == null || max > 0) { "maxParameters must be positive, was $max" }
        require(min == null || max == null || min <= max) { "minParameters $min is above maxParameters $max" }
    }

    fun firstPage(query: String, options: SearchOptions): String {
        checkRanges(options)
        val original = options.quantizedFrom
        require(original == null || isValidRepoId(original)) { "invalid HF repo id: $original" }
        val min = options.minParameters
        val max = options.maxParameters
        val params =
            buildList {
                query.trim().takeIf { it.isNotEmpty() }?.let { add("search=${encode(it)}") }
                add("filter=gguf")
                original?.let { add("filter=" + encode("$QUANTIZED_TAG$it")) }
                add("sort=${sortKey(options.sort)}")
                add("direction=-1")
                add("limit=${options.limit}")
                EXPANDED_FIELDS.forEach { add("expand[]=$it") }
                options.author
                    ?.trim()
                    ?.takeIf { it.isNotEmpty() }
                    ?.let { add("author=${encode(it)}") }
                if (options.takesImages) add("pipeline_tag=$IMAGE_TASK")
                listOfNotNull(min?.let { "min:$it" }, max?.let { "max:$it" })
                    .takeIf { it.isNotEmpty() }
                    ?.let { add("num_parameters=" + it.joinToString(",")) }
                if (options.hideGated) add("gated=false")
            }
        return "${endpoint}api/models?" + params.joinToString("&")
    }

    /** A cursor's page, only on the endpoint's origin: a stored cursor is text an app hands back. */
    suspend fun next(transport: Transport, cursor: SearchCursor): SearchPage {
        val url = runCatching { URL(cursor.value) }.getOrNull()
        require(url != null && sameOrigin(url, origin)) { "a search cursor must be on the hub's endpoint" }
        return page(transport, cursor.value)
    }

    suspend fun page(transport: Transport, url: String): SearchPage {
        val answer = getJson(transport, url, "search")
        val items = answer.json as? JsonArray ?: throw invalidAnswer("search")
        return SearchPage(group(items.mapNotNull(::repoOf)), nextPage(url, answer.headers)?.let(::SearchCursor))
    }

    /** The Hub pages through `Link: <…>; rel="next"`; a next page off the endpoint's origin is not followed. */
    private fun nextPage(current: String, headers: Map<String, List<String>>): String? {
        val link = headers["link"].orEmpty().firstNotNullOfOrNull { NEXT_LINK.find(it)?.groupValues?.get(1) }
        val next = link?.let { runCatching { URL(URL(current), it) }.getOrNull() } ?: return null
        return next.toString().takeIf { sameOrigin(next, origin) }
    }

    private fun repoOf(element: JsonElement): SearchRepo? {
        val item = element as? JsonObject ?: return null
        val id = item.stringOrNull("id")?.takeIf(::isValidRepoId) ?: return null
        val tags = item.tags()
        val takesImages = item.stringOrNull("pipeline_tag") == IMAGE_TASK || "vision" in tags || "multimodal" in tags
        return SearchRepo(
            id,
            item.longOrZero("downloads"),
            item.longOrZero("likes"),
            takesImages,
            quantizedBase(tags),
            item.stringOrNull("pipeline_tag"),
            tags,
            item.stringOrNull("lastModified"),
            (item["gguf"] as? JsonObject)?.let(::ggufSummary),
        )
    }

    private fun ggufSummary(gguf: JsonObject): GgufSummary? {
        val parameters = gguf.longOrZero("total").takeIf { it > 0 } ?: return null
        val contextLength = (gguf["context_length"] as? JsonPrimitive)?.longOrNull
        return GgufSummary(
            parameters,
            gguf.stringOrNull("architecture").orEmpty(),
            contextLength,
            "chat_template" in gguf,
        )
    }

    /** Groups by the original, case-insensitively as the Hub does; a group sits where its first repo did. */
    private fun group(repos: List<SearchRepo>): List<SearchResult> =
        repos
            .groupBy { (it.baseModel ?: it.id).lowercase() }
            .values
            .map { members -> SearchResult(members.first().baseModel ?: members.first().id, members) }

    /** Every model GGUF once, its split parts summed (upstream's split naming), and whether a projector is there. */
    suspend fun files(resolver: Resolver, repo: String): RepoFiles {
        require(isValidRepoId(repo)) { "invalid HF repo id: $repo" }
        val listing = resolver.list(repo)
        val ggufs = listing.files.filter { it.path.endsWith(".gguf") }
        val quantizations =
            ggufs
                .filter { isModelGguf(it.path) }
                .groupBy { splitKey(it.path) }
                .values
                .map { parts ->
                    val first = parts.minBy { splitInfo(it.path).index }
                    val split = splitInfo(first.path)
                    Quantization(
                        name = split.tag.ifEmpty { first.path.substringAfterLast('/').removeSuffix(".gguf") },
                        path = first.path,
                        sizeBytes = parts.sumOf { it.sizeBytes },
                        parts = parts.size,
                        model = HfModel("$repo#${first.path}"),
                        encoderBytes = findBestSibling(listing.files, first.path, "mmproj", split.tag)?.sizeBytes ?: 0L,
                    )
                }
        val encoder = ggufs.any { it.path.substringAfterLast('/').contains("mmproj") }
        return RepoFiles(repo, listing.commit, quantizations, encoder, listing.offline)
    }

    private companion object {
        const val MAX_LIMIT = 100
        const val IMAGE_TASK = "image-text-to-text"
        val EXPANDED_FIELDS = listOf("downloads", "likes", "tags", "pipeline_tag", "lastModified", "gguf")
        val NEXT_LINK = Regex("<([^>]+)>\\s*;\\s*rel=\"?next\"?")

        fun sortKey(sort: SearchSort): String =
            when (sort) {
                SearchSort.Downloads -> "downloads"
                SearchSort.Likes -> "likes"
                SearchSort.Trending -> "trendingScore"
                SearchSort.RecentlyUpdated -> "lastModified"
                SearchSort.Newest -> "createdAt"
            }

        /** The parts of one split file share a key (upstream's `-0000n-of-0000m` naming); a whole file is its own. */
        fun splitKey(path: String): String =
            splitInfo(path).let { split -> if (split.count > 1) "${split.prefix}#${split.count}" else path }

        fun encode(value: String): String = URLEncoder.encode(value, Charsets.UTF_8.name())
    }
}
