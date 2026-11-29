package com.suhel.llamabro.hub.internal

import java.io.File

/**
 * Every path of the cache, built in one place. The tree under [root] is upstream's, so a cache and `llama-server`
 * read each other's: `models--org--name/snapshots/<commit>/<path>`, `blobs/<oid>` and `refs/<branch>`. Beside it are
 * the SDK's own folders, `.locks` and `.llamabro`. A path built another way would orphan or delete a blob, so no
 * other code spells these names.
 */
internal class CacheLayout(val root: File) {
    /** Upstream's folder of [repo]. */
    fun repoDir(repo: String): File = File(root, repoFolder(repo))

    fun refsDir(repo: String): File = File(repoDir(repo), "refs")

    /** The file that names the commit [branch] of [repo] was last seen at. */
    fun ref(repo: String, branch: String): File = File(refsDir(repo), branch)

    fun snapshotsDir(repo: String): File = File(repoDir(repo), "snapshots")

    fun snapshotDir(repo: String, commit: String): File = File(snapshotsDir(repo), commit)

    /** [path]'s entry in [commit]'s snapshot of [repo]: a link to its blob, or the bytes themselves when degraded. */
    fun snapshotEntry(repo: String, commit: String, path: String): File = File(snapshotDir(repo, commit), path)

    fun blobsDir(repo: String): File = File(repoDir(repo), "blobs")

    fun blob(repo: String, oid: String): File = File(blobsDir(repo), oid)

    /** Upstream's name for a blob still being downloaded. */
    fun partialBlob(repo: String, oid: String): File = File(blobsDir(repo), "$oid$PARTIAL_SUFFIX")

    /** The lock one writer of [name] in [repo] holds (an oid, or `delete`), outside the repo's own tree. */
    fun blobLock(repo: String, name: String): File = File(root, ".locks/${repoFolder(repo)}/$name.lock")

    /** The lock that makes deletes of one repo run one at a time. */
    fun deleteLock(repo: String): File = blobLock(repo, DELETE_LOCK)

    /** The SDK's records of one kind: [folder] is `plans` or `installed`. */
    fun recordsDir(folder: String): File = File(root, ".llamabro/$folder")

    fun record(folder: String, digest: String): File = File(recordsDir(folder), "$digest.json")

    /** A folder for the header stubs of one sampling read, which its reader removes. */
    fun samplingDir(id: String): File = File(root, ".llamabro/sampling/$id")

    /** A folder for the header stubs of one fit estimate of the file [oid], which its owner removes. */
    fun estimateDir(oid: String, id: String): File = File(root, ".llamabro/estimate/$oid/$id")

    private companion object {
        const val PARTIAL_SUFFIX = ".downloadInProgress"
        const val DELETE_LOCK = "delete"
    }
}
