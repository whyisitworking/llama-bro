package com.suhel.llamabro.hub.internal

import com.suhel.llamabro.hub.HubException
import com.suhel.llamabro.hub.spi.Response
import com.suhel.llamabro.hub.spi.Storage
import com.suhel.llamabro.hub.spi.Transport
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import java.io.File
import java.io.IOException

/** One repository listing, online or reconstructed from the snapshot tree. */
internal class RepoListing(val commit: String, val files: List<RepoFile>, val offline: Boolean)

/**
 * Port of hf-cache.cpp's get_repo_commit/get_repo_files and download.cpp's offline fallback. A [look]
 * (`hasUpdate`, a header-only fit) leaves the branch's ref as it is, and falls back to the cache only when the Hub
 * can't be reached: any HTTP answer (a refusal, a rate limit, a 5xx, malformed JSON) is thrown, so a look never passes
 * off the cache as the Hub's answer (D64).
 */
internal class Resolver(
    endpoint: String,
    private val layout: CacheLayout,
    private val transport: Transport,
    private val storage: Storage,
    private val look: Boolean = false,
) {
    private val endpoint = withTrailingSlash(endpoint)

    @Suppress("InstanceOfCheckForException") // a boundary that classifies what it caught
    suspend fun list(repo: String): RepoListing =
        withContext(Dispatchers.IO) {
            require(isValidRepoId(repo)) { "invalid HF repo id: $repo" }
            try {
                listOnline(repo)
            } catch (
                @Suppress("TooGenericExceptionCaught") e: Exception,
            ) {
                if (e is CancellationException) throw e
                // A look answers from the cache only when the Hub can't be reached: an HTTP answer (a refusal, a 5xx,
                // malformed JSON) is the Hub's, and passing the cache off as it would hide it (D64).
                if (look && !isUnreachable(e)) throw asHubFailure(repo, e)
                cachedListing(repo) ?: throw asHubFailure(repo, e)
            }
        }

    private fun asHubFailure(repo: String, e: Exception): HubException =
        e as? HubException ?: HubException.Network("listing $repo failed: ${e.message}", e, true)

    /** The branch's commit and its file tree from the Hub, falling back to the cache when the tree comes back empty. */
    private suspend fun listOnline(repo: String): RepoListing {
        val (branch, commit) = pickBranch(repo, branches(repo))
        if (!look) writeAtomic(layout.ref(repo, branch), commit.toByteArray(), storage)
        val tree =
            listingJson("${endpoint}api/models/$repo/tree/$commit?recursive=true", repo) as? JsonArray
                ?: throw invalidResponse(repo, "tree")
        val files = filesOf(tree, layout.snapshotDir(repo, commit))
        // download.cpp falls back to the cache whenever the online listing is empty.
        return if (files.isEmpty()) {
            cachedListing(
                repo,
            ) ?: RepoListing(commit, files, false)
        } else {
            RepoListing(commit, files, false)
        }
    }

    /** The repo's branches as (name, commit), leaving out any whose name or commit isn't safe to use. */
    private suspend fun branches(repo: String): List<Pair<String, String>> {
        val refs =
            listingJson("${endpoint}api/models/$repo/refs", repo) as? JsonObject
                ?: throw invalidResponse(repo, "refs")
        val refsDir = layout.refsDir(repo).toPath()
        return (refs["branches"] as? JsonArray).orEmpty().mapNotNull { entry ->
            val obj = entry as? JsonObject ?: return@mapNotNull null
            val name = obj.stringOrNull("name") ?: return@mapNotNull null
            val commit = obj.stringOrNull("targetCommit") ?: return@mapNotNull null
            if (isValidCommit(commit) && isValidSubpath(refsDir, name)) name to commit else null
        }
    }

    private fun pickBranch(repo: String, branches: List<Pair<String, String>>): Pair<String, String> =
        branches.firstOrNull { it.first == "main" } ?: branches.firstOrNull()
            ?: throw HubException.Network("no valid branch in $repo", null, true)

    /** The files of a tree listing: those with a safe path and a digest to verify them by (D40). */
    private fun filesOf(tree: JsonArray, snapshotDir: File): List<RepoFile> =
        tree.mapNotNull { entry ->
            val obj = entry as? JsonObject ?: return@mapNotNull null
            if (obj.stringOrNull("type") != "file") return@mapNotNull null
            val path = obj.stringOrNull("path") ?: return@mapNotNull null
            if (!isValidSubpath(snapshotDir.toPath(), path)) return@mapNotNull null
            // As get_repo_files: an lfs object supplies the oid, and only without one is the git oid used.
            val lfs = obj["lfs"] as? JsonObject
            val oid = (if (lfs != null) lfs.stringOrNull("oid") else obj.stringOrNull("oid")) ?: return@mapNotNull null
            if (!isValidOid(oid)) return@mapNotNull null
            val size = ((lfs?.get("size") ?: obj["size"]) as? JsonPrimitive)?.longOrNull ?: 0L
            RepoFile(path, oid, size)
        }

    private fun invalidResponse(repo: String, what: String) =
        HubException.Network("invalid Hub $what response for $repo", null, true)

    // Not [com.suhel.llamabro.hub.internal.getJson]: a listing words a refusal for the repo's gating (the token to set)
    // and with the Hub's own error text, and needs no headers. Invalid JSON reads "from $url" here, "for $what" there.
    private suspend fun listingJson(url: String, repo: String): JsonElement {
        transport.open("GET", url, mapOf("Accept" to "application/json")).use { response ->
            val body =
                response.body
                    ?.bufferedReader()
                    ?.use { it.readText() }
                    .orEmpty()
            statusFailure(response, body, repo)?.let { throw it }
            try {
                return Json.parseToJsonElement(body)
            } catch (e: SerializationException) {
                throw HubException.Network("invalid Hub JSON from $url", e, true)
            }
        }
    }

    /** What a non-200 answer means, or null for a 200. */
    private fun statusFailure(response: Response, body: String, repo: String): HubException? =
        if (response.status == HttpStatus.OK) {
            null
        } else {
            hubFailure(
                response,
                unauthorized =
                    "gated or private repo $repo: set HubConfig.token and accept the model's terms on " +
                        "huggingface.co",
                notFound = "repository not found: $repo",
                other = errorText(body),
            )
        }

    private fun errorText(body: String): String =
        try {
            Json
                .parseToJsonElement(body)
                .jsonObject["error"]
                ?.jsonPrimitive
                ?.content ?: body
        } catch (_: Exception) {
            body
        }

    internal fun cachedListing(repo: String): RepoListing? {
        val refsDir = layout.refsDir(repo)
        // A ref is its file's first line, as upstream reads it; writeAtomic's temp files are not refs.
        val refs =
            refsDir
                .listFiles()
                .orEmpty()
                .filter {
                    it.isFile && !it.name.contains(".tmp-") &&
                        isValidSubpath(refsDir.toPath(), it.name)
                }.mapNotNull { file ->
                    file
                        .useLines { it.firstOrNull() }
                        ?.trim()
                        ?.takeIf(::isValidCommit)
                        ?.let { file.name to it }
                }
        val commit =
            (refs.firstOrNull { it.first == "main" } ?: refs.minByOrNull { it.first })?.second
                ?: return null
        val snapshotDir = layout.snapshotDir(repo, commit)
        if (!snapshotDir.exists()) return null
        val files =
            snapshotDir
                .walkTopDown()
                .filter { it.isFile }
                .mapNotNull { file ->
                    val path =
                        snapshotDir
                            .toPath()
                            .relativize(file.toPath())
                            .toString()
                            .replace(File.separatorChar, '/')
                    if (isValidSubpath(snapshotDir.toPath(), path)) RepoFile(path, null, file.length()) else null
                }.sortedBy { it.path }
                .toList()
        return if (files.isEmpty()) null else RepoListing(commit, files, true)
    }
}

/** No route to the Hub, as opposed to an answer from it ([HubException.Network.unreachable]). */
internal fun isUnreachable(e: Throwable): Boolean = e is IOException || (e is HubException.Network && e.unreachable)
