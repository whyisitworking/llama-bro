package com.suhel.llamabro.hub.internal

import org.junit.Assert.assertEquals
import org.junit.Test
import java.io.File

/**
 * Every path is pinned to its literal text: upstream's tree (so `llama-server` reads the cache) and ours. A path built
 * differently orphans or deletes a blob.
 */
internal class CacheLayoutTest {
    private val root = File("/cache")
    private val layout = CacheLayout(root)
    private val repo = "org/name"
    private val commit = "c0ffee"
    private val oid = "ab12"

    @Test fun upstreamsTree() {
        assertEquals("/cache/models--org--name", layout.repoDir(repo).path)
        assertEquals("/cache/models--org--name/refs", layout.refsDir(repo).path)
        assertEquals("/cache/models--org--name/refs/main", layout.ref(repo, "main").path)
        assertEquals("/cache/models--org--name/refs/refs/pr/1", layout.ref(repo, "refs/pr/1").path)
        assertEquals("/cache/models--org--name/snapshots", layout.snapshotsDir(repo).path)
        assertEquals("/cache/models--org--name/snapshots/c0ffee", layout.snapshotDir(repo, commit).path)
        assertEquals(
            "/cache/models--org--name/snapshots/c0ffee/sub/m.gguf",
            layout.snapshotEntry(repo, commit, "sub/m.gguf").path,
        )
        assertEquals("/cache/models--org--name/blobs", layout.blobsDir(repo).path)
        assertEquals("/cache/models--org--name/blobs/ab12", layout.blob(repo, oid).path)
        assertEquals("/cache/models--org--name/blobs/ab12.downloadInProgress", layout.partialBlob(repo, oid).path)
    }

    @Test fun ourFolders() {
        assertEquals("/cache/.locks/models--org--name/ab12.lock", layout.blobLock(repo, oid).path)
        assertEquals("/cache/.locks/models--org--name/delete.lock", layout.deleteLock(repo).path)
        assertEquals("/cache/.llamabro/plans", layout.recordsDir("plans").path)
        assertEquals("/cache/.llamabro/installed/abc.json", layout.record("installed", "abc").path)
        assertEquals("/cache/.llamabro/sampling/id", layout.samplingDir("id").path)
        assertEquals("/cache/.llamabro/estimate/ab12/id", layout.estimateDir(oid, "id").path)
    }

    @Test fun rootIsTheCacheFolder() {
        assertEquals(root, layout.root)
    }
}
