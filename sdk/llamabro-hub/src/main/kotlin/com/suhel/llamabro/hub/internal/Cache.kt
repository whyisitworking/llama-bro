package com.suhel.llamabro.hub.internal

import com.suhel.llamabro.hub.CachedModel
import com.suhel.llamabro.hub.HfModel
import com.suhel.llamabro.hub.HubFile
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.io.File
import java.nio.file.Files
import java.nio.file.NoSuchFileException
import java.nio.file.Path

/** Local cache enumeration and upstream-compatible removal. No network requests. */
internal class Cache(private val layout: CacheLayout, private val onPhase: (HubPhase) -> Unit = {}) {
    /**
     * The installed copies whose files are all on disk (D64, D107): what `source` loads. Upstream's view, the snapshot
     * `refs/main` names, follows a ref that an online plan or a cancelled update moves off a complete copy, and can't
     * tell a stopped download from a finished one.
     */
    fun list(): List<CachedModel> =
        installedCopies(PlanStore.readEvery(layout, PlanStore.INSTALLED))
            .distinctBy { it.model.toString() }
            .sortedBy { it.model.toString() }

    /** Each installed record whose files are all on disk, named `repo:TAG` by its model file's tag. */
    private fun installedCopies(installed: List<Pair<HfModel, PlanStore.Record>>): List<CachedModel> =
        installed.mapNotNull { (model, record) ->
            val parts = record.files.filter { it.role == HubFile.Role.Model }
            if (parts.isEmpty() || !onDisk(model, record)) return@mapNotNull null
            val tag = splitInfo(parts.first().path).tag
            CachedModel(if (tag.isEmpty()) model else HfModel("${model.repo}:$tag"), parts.sumOf { it.size })
        }

    /** Whether every file [record] names is in its snapshot at its recorded size. */
    private fun onDisk(model: HfModel, record: PlanStore.Record): Boolean =
        record.files.all { file ->
            val path = layout.snapshotEntry(file.repo ?: model.repo, file.commit ?: record.commit, file.path)
            path.isFile && path.length() == file.size
        }

    suspend fun delete(model: HfModel): Boolean {
        val repoDir = layout.repoDir(model.repo)
        val tag = model.tag?.uppercase()
        val removed =
            when {
                // "org/repo#file": that file (all its split parts) only; the repo's other quants stay
                model.file != null -> {
                    removeEntries(model.repo) { files ->
                        files
                            .firstOrNull { it.path == model.file }
                            ?.let { file -> splitFiles(files, file).map { it.path }.toSet() }
                            .orEmpty()
                    }
                }

                tag == null -> {
                    repoDir.isDirectory && repoDir.deleteRecursively()
                }

                else -> {
                    removeTag(model.repo, tag)
                }
            }
        val plans = removePlans(model)
        // A removed selection's unfinished downloads go too, unless another selection still plans them. Each under its
        // blob's lock, so a download in another process finishes or lets go of it first.
        var partialsRemoved = false
        for (oid in plans.orphanedOids) {
            val removedPartial =
                Locks.withFileLock(layout.blobLock(model.repo, oid), { onPhase(HubPhase.LockWait) }) {
                    layout.partialBlob(model.repo, oid).delete()
                }
            partialsRemoved = removedPartial || partialsRemoved
        }
        return removed || plans.any || partialsRemoved
    }

    /** Removes the snapshot entries [select] picks in each snapshot, then the blobs no entry links any more. */
    private suspend fun removeEntries(repo: String, select: (List<RepoFile>) -> Set<String>): Boolean {
        val snapshots = layout.snapshotsDir(repo)
        if (!snapshots.isDirectory) return false
        val toRemove =
            snapshotDirs(snapshots).flatMap { snapshot ->
                select(snapshotFiles(snapshot)).map { File(snapshot, it).toPath() }
            }
        return removeAndCollect(repo, toRemove)
    }

    private fun snapshotDirs(snapshots: File): List<File> = snapshots.listFiles().orEmpty().filter { it.isDirectory }

    private fun snapshotFiles(snapshot: File): List<RepoFile> =
        snapshot
            .walkTopDown()
            .filter { it.isFile }
            .mapNotNull { file ->
                val relative =
                    snapshot
                        .toPath()
                        .relativize(file.toPath())
                        .toString()
                        .replace(File.separatorChar, '/')
                if (isValidSubpath(snapshot.toPath(), relative)) RepoFile(relative, sizeBytes = file.length()) else null
            }.toList()

    private suspend fun removeTag(repo: String, tag: String): Boolean {
        val snapshots = layout.snapshotsDir(repo)
        if (!snapshots.isDirectory) return false
        val toRemove = mutableListOf<Path>()
        for (snapshot in snapshotDirs(snapshots)) {
            val files = snapshotFiles(snapshot)
            val inUse =
                files
                    .asSequence()
                    .mapNotNull { file ->
                        val info = splitInfo(file.path)
                        info.tag.takeIf {
                            info.index == 1 && it.isNotEmpty() && it != tag &&
                                !nameIsSidecar(info.prefix)
                        }
                    }.distinct()
                    .flatMap { otherTag ->
                        val primary = findBestModel(files, otherTag)
                        if (primary == null) {
                            emptySequence()
                        } else {
                            sequence {
                                yieldAll(splitFiles(files, primary).map { it.path })
                                for (keyword in sidecarKeywords) {
                                    findBestSibling(
                                        files,
                                        primary.path,
                                        keyword,
                                        if (keyword == "dflash-") otherTag else "",
                                    )?.let { yield(it.path) }
                                }
                            }
                        }
                    }.toSet()
            for (file in files) {
                if (splitInfo(file.path).tag == tag && file.path !in inUse) {
                    toRemove.add(File(snapshot, file.path).toPath())
                }
            }
        }
        return removeAndCollect(repo, toRemove)
    }

    /**
     * Removes [toRemove], then each blob they linked that no entry links any more. Each blob is checked again and
     * removed under its download lock, so a download of another tag that links it meanwhile keeps it, and one that
     * comes after finds it gone and fetches it again.
     */
    private suspend fun removeAndCollect(repo: String, toRemove: List<Path>): Boolean {
        if (toRemove.isEmpty()) return false
        val snapshots = layout.snapshotsDir(repo)
        val blobs =
            layout
                .blobsDir(repo)
                .toPath()
                .toAbsolutePath()
                .normalize()
        val removedBlobTargets = toRemove.mapNotNull { path -> blobTarget(path, blobs) }.toSet()
        for (path in toRemove) Files.deleteIfExists(path)
        onPhase(HubPhase.DeleteEntries)
        for (blob in removedBlobTargets) {
            Locks.withFileLock(layout.blobLock(repo, blob.fileName.toString()), { onPhase(HubPhase.LockWait) }) {
                val linked =
                    snapshots
                        .walkTopDown()
                        .any { Files.isSymbolicLink(it.toPath()) && blobTarget(it.toPath(), blobs) == blob }
                if (!linked) Files.deleteIfExists(blob)
            }
        }
        return true
    }

    /** The blob [link] points to, or null: no link, or one a download's reclaim removed since it was listed. */
    private fun blobTarget(link: Path, blobs: Path): Path? {
        if (!Files.isSymbolicLink(link)) return null
        val target =
            try {
                link.parent
                    .resolve(Files.readSymbolicLink(link))
                    .toAbsolutePath()
                    .normalize()
            } catch (_: NoSuchFileException) {
                return null
            }
        return target.takeIf { it.startsWith(blobs) }
    }

    /**
     * Removes [model]'s plan records (a bare repo: all of them) and returns whether any went, with the oids those
     * records planned in [model]'s repo that no remaining record plans.
     */
    private fun removePlans(model: HfModel): RemovedPlans {
        val tag = model.tag?.uppercase()
        val removedOids = mutableSetOf<String>()
        val keptOids = mutableSetOf<String>()
        var removed = false
        // The installed records go with the plans: a removed copy is no longer the one that loads (D64).
        val records =
            listOf(PlanStore.PLANS, PlanStore.INSTALLED).flatMap {
                layout
                    .recordsDir(it)
                    .listFiles()
                    .orEmpty()
                    .asList()
            }
        for (plan in records) {
            val record = readPlan(plan) ?: continue
            val sameRepo = record.reference.repo == model.repo
            if (sameRepo && covers(model, tag, record.reference) && plan.delete()) {
                removed = true
                removedOids += record.oids
            } else if (sameRepo) {
                keptOids += record.oids
            }
        }
        return RemovedPlans(removed, removedOids - keptOids)
    }

    /** Whether [removePlans] removed any record, and the oids only the removed ones planned. */
    private class RemovedPlans(val any: Boolean, val orphanedOids: Set<String>)

    /** What a plan file says: the model it was made for and the oids of its files. */
    private class PlanRecord(val reference: HfModel, val oids: List<String>)

    private fun readPlan(plan: File): PlanRecord? {
        if (!plan.isFile || plan.extension != "json") return null
        val json = runCatching { Json.parseToJsonElement(plan.readText()).jsonObject }.getOrNull() ?: return null
        val reference =
            runCatching { json["model"]?.jsonPrimitive?.content?.let(HfModel::parse) }.getOrNull() ?: return null
        val oids =
            runCatching {
                json["files"]?.jsonArray.orEmpty().mapNotNull { it.jsonObject["oid"]?.jsonPrimitive?.contentOrNull }
            }.getOrDefault(emptyList()).filter(::isValidOid)
        return PlanRecord(reference, oids)
    }

    /** Whether removing [model] (a bare repo removes every plan of it) takes this plan's [reference] with it. */
    private fun covers(model: HfModel, tag: String?, reference: HfModel): Boolean =
        when {
            model.file != null -> reference.file == model.file
            tag == null -> true
            else -> reference.file == null && reference.tag?.uppercase() == tag
        }

    private companion object {
        val sidecarKeywords = listOf("mmproj", "mtp-", "dflash-", "eagle3-", "dspark-")
    }
}
