package com.suhel.llamabro.hub.internal

import com.suhel.llamabro.LogLevel
import com.suhel.llamabro.Logger
import com.suhel.llamabro.hub.HubException
import com.suhel.llamabro.hub.HubFile
import com.suhel.llamabro.hub.spi.Response
import com.suhel.llamabro.hub.spi.Storage
import com.suhel.llamabro.hub.spi.Transport
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import java.security.MessageDigest
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.coroutines.coroutineContext

/** Downloads one immutable blob, then links it into upstream's snapshot layout. */
internal class BlobDownloader(
    private val endpoint: String,
    private val layout: CacheLayout,
    private val transport: Transport,
    private val storage: Storage,
    private val logger: Logger?,
    private val degradedSymlinks: AtomicBoolean,
    private val openOutput: (File, Boolean) -> FileOutputStream,
    private val createSymlink: (Path, Path) -> Unit,
    private val onPhase: (HubPhase) -> Unit,
) {
    suspend fun download(file: HubFile, progress: suspend (Long, Boolean) -> Unit) =
        withContext(Dispatchers.IO) {
            val snapshot = layout.snapshotEntry(file.sourceRepo, file.sourceCommit, file.path)
            val oid =
                file.oid
                    ?: if (snapshot.isFile) {
                        return@withContext
                    } else {
                        throw HubException.NotFound("offline file missing: ${file.path}", emptyList())
                    }
            // A degraded entry holds its own bytes, with no blob to wait for. A linked one is checked under the lock
            // only: an update's reclaim and a delete decide under it whether its blob goes (LocalCopies, Cache).
            if (snapshot.isFile && !Files.isSymbolicLink(snapshot.toPath())) return@withContext
            val blob = layout.blob(file.sourceRepo, oid)
            Locks.withFileLock(layout.blobLock(file.sourceRepo, oid), { onPhase(HubPhase.LockWait) }) {
                if (snapshot.isFile) return@withFileLock
                if (!blob.isFile) fetch(file, oid, blob, progress)
                finish(blob, snapshot)
            }
        }

    private suspend fun fetch(file: HubFile, oid: String, blob: File, progress: suspend (Long, Boolean) -> Unit) =
        BlobFetch(file, oid, blob, progress).run()

    /** One blob's download: up to [MAX_ATTEMPTS] tries, each resuming a partial file that the digest vouches for. */
    private inner class BlobFetch(
        private val file: HubFile,
        oid: String,
        private val blob: File,
        private val progress: suspend (Long, Boolean) -> Unit,
    ) {
        private val url = resolveUrl(endpoint, file)
        private val partial = layout.partialBlob(file.sourceRepo, oid)

        @Suppress("InstanceOfCheckForException") // a boundary that classifies what it caught
        suspend fun run() {
            checkNotNull(blob.parentFile).mkdirs()
            var lastError: Exception? = null
            for (attempt in 0 until MAX_ATTEMPTS) {
                if (attempt > 0) delay(attempt * RETRY_BACKOFF_MS)
                try {
                    attemptOnce()
                    return
                } catch (
                    @Suppress("TooGenericExceptionCaught") e: Exception,
                ) {
                    // A stop closes the connection under a blocked read, which fails as an IOException: it is the stop.
                    coroutineContext.ensureActive()
                    // Only a network failure that may pass gets another try. Cancelled, wrong bytes, a refusal (a 4xx),
                    // or a bug (a parse error) would end the same way again.
                    lastError =
                        when {
                            e is IOException -> failureOf(e)
                            e is HubException.Network && e.retryable -> e
                            else -> throw e
                        }
                }
            }
            throw lastError ?: HubException.Network("download failed: ${file.path}", null, true)
        }

        private fun failureOf(e: IOException): HubException {
            val message = e.message.orEmpty()
            if ("ENOSPC" in message || "No space left" in message) {
                throw HubException.InsufficientStorage(
                    (file.sizeBytes - partial.length()).coerceAtLeast(0),
                    storage.allocatableBytes(layout.root),
                    e,
                )
            }
            return HubException.Network("download ${file.path}: ${e.message}", e, true)
        }

        private suspend fun attemptOnce() {
            if (commitCompletePartial()) return
            val (total, supportsRanges) = headInfo()
            if (partial.isFile && (!supportsRanges || partial.length() > total)) discardPartial()
            var offset = partial.takeIf { it.isFile }?.length() ?: 0L
            var digest = digestFor(file, total)
            if (offset > 0) {
                progress(0, true)
                hashInto(digest, partial)
            }
            if (offset == total) {
                // Killed after the last byte but before the rename: the digest decides, no request needed.
                if (matchesOid(digest)) return commit(partial, blob)
                discardPartial()
                offset = 0
                digest = digestFor(file, total)
            }
            receive(offset, digest)
            if (partial.length() != total) {
                throw HubException.Network("incomplete ${file.path}: ${partial.length()} of $total bytes", null, true)
            }
            val actual = hex(digest.digest())
            if (!actual.equals(file.oid, ignoreCase = true)) {
                discardPartial()
                throw HubException.IntegrityMismatch(file.path, checkNotNull(file.oid), actual)
            }
            commit(partial, blob)
        }

        /**
         * D44: a partial as long as the listed file, killed before the rename, is checked against its digest before any
         * request; a match needs none. True when it matched and was committed.
         */
        private suspend fun commitCompletePartial(): Boolean {
            if (!partial.isFile || partial.length() != file.sizeBytes) return false
            progress(0, true)
            val digest = digestFor(file, file.sizeBytes)
            hashInto(digest, partial)
            if (!matchesOid(digest)) {
                discardPartial()
                return false
            }
            commit(partial, blob)
            return true
        }

        private fun matchesOid(digest: MessageDigest) = hex(digest.digest()).equals(file.oid, ignoreCase = true)

        /** The file's length and whether the server resumes; download.cpp resumes unless Accept-Ranges says "none". */
        private suspend fun headInfo(): Pair<Long, Boolean> =
            transport.open("HEAD", url).use { response ->
                checkStatus(response, file.path)
                val length = response.headers["content-length"]?.firstOrNull()?.toLongOrNull() ?: file.sizeBytes
                length to (response.headers["accept-ranges"]?.firstOrNull()?.let { it != "none" } ?: false)
            }

        /** Appends the rest of the file (from [start]) to the partial, hashing as it goes. */
        private suspend fun receive(start: Long, digest: MessageDigest) {
            transport.open("GET", url, range = start.takeIf { it > 0 }).use { response ->
                rejection(response, start)?.let { throw it }
                val body = response.body ?: throw HubException.Network("empty body for ${file.path}", null, true)
                copy(body, start, digest)
            }
        }

        /** Why this answer to a (resumed) request can't be used, or null when it can. */
        private suspend fun rejection(response: Response, start: Long): HubException? {
            if (start > 0 && response.status != HttpStatus.PARTIAL_CONTENT) {
                if (response.status != HttpStatus.RANGE_NOT_SATISFIABLE &&
                    response.status != HttpStatus.OK
                ) {
                    return statusError(response, file.path)
                }
                // The server won't resume this partial: it went, and a try from the first byte can work.
                discardPartial()
                return HubException.Network("HTTP ${response.status} resuming ${file.path}; restarting", null, true)
            }
            return if (response.status == HttpStatus.OK ||
                response.status == HttpStatus.PARTIAL_CONTENT
            ) {
                null
            } else {
                statusError(response, file.path)
            }
        }

        private suspend fun copy(body: InputStream, start: Long, digest: MessageDigest) {
            var offset = start
            var signalledMidBody = offset >= MID_BODY_BYTES
            openOutput(partial, start > 0).use { output ->
                val buffer = ByteArray(BUFFER_BYTES)
                while (true) {
                    coroutineContext.ensureActive()
                    val count = body.read(buffer)
                    if (count < 0) break
                    output.write(buffer, 0, count)
                    digest.update(buffer, 0, count)
                    offset += count
                    progress(count.toLong(), false)
                    if (!signalledMidBody && offset >= MID_BODY_BYTES) {
                        signalledMidBody = true
                        onPhase(HubPhase.MidBody)
                    }
                }
                output.fd.sync()
            }
        }

        private suspend fun discardPartial() {
            val length = partial.length()
            if (partial.delete() && length > 0) progress(-length, false) // its bytes were counted as done
        }
    }

    private suspend fun hashInto(digest: MessageDigest, file: File) {
        file.inputStream().buffered(BUFFER_BYTES).use { input ->
            val buffer = ByteArray(BUFFER_BYTES)
            while (true) {
                coroutineContext.ensureActive()
                val count = input.read(buffer)
                if (count < 0) break
                digest.update(buffer, 0, count)
            }
        }
    }

    private fun commit(partial: File, blob: File) {
        onPhase(HubPhase.BeforeRename)
        Files.move(partial.toPath(), blob.toPath(), StandardCopyOption.ATOMIC_MOVE)
        storage.fsyncDir(checkNotNull(blob.parentFile))
    }

    private fun hex(bytes: ByteArray): String = bytes.joinToString("") { "%02x".format(Locale.ROOT, it) }

    private fun digestFor(file: HubFile, total: Long): MessageDigest {
        val digest = MessageDigest.getInstance(if (checkNotNull(file.oid).length == SHA256_HEX) "SHA-256" else "SHA-1")
        if (file.oid.length == SHA1_HEX) digest.update("blob $total\u0000".toByteArray(Charsets.UTF_8))
        return digest
    }

    private fun finish(blob: File, snapshot: File) {
        if (snapshot.isFile) return
        val directory = checkNotNull(snapshot.parentFile)
        directory.mkdirs()
        onPhase(HubPhase.BeforeLink)
        // A dangling link left at the entry (its blob gone) is replaced, not mistaken for missing symlink support.
        if (Files.isSymbolicLink(snapshot.toPath())) Files.delete(snapshot.toPath())
        if (!degradedSymlinks.get()) {
            var linked = false
            try {
                val relative = directory.toPath().relativize(blob.toPath())
                createSymlink(snapshot.toPath(), relative)
                linked = true
            } catch (e: IOException) {
                degradeSymlinks(e)
            } catch (e: UnsupportedOperationException) {
                degradeSymlinks(e)
            } catch (e: SecurityException) {
                degradeSymlinks(e)
            }
            // Outside the catch: an fsync failure (AndroidStorage's ErrnoException) is no reason to stop making links.
            if (linked) {
                storage.fsyncDir(directory)
                return
            }
        }
        try {
            Files.move(blob.toPath(), snapshot.toPath(), StandardCopyOption.ATOMIC_MOVE)
        } catch (_: IOException) {
            // Copy beside the entry, then rename: a kill mid-copy never leaves a short file at the entry.
            val temp = File(snapshot.path + ".tmp-copy")
            Files.copy(blob.toPath(), temp.toPath(), StandardCopyOption.REPLACE_EXISTING)
            Files.move(temp.toPath(), snapshot.toPath(), StandardCopyOption.ATOMIC_MOVE)
        }
        storage.fsyncDir(directory)
    }

    /** From now on entries hold their own bytes: links failed, or this file system or process may not make them. */
    private fun degradeSymlinks(cause: Exception) {
        if (degradedSymlinks.compareAndSet(false, true)) {
            logger?.log(LogLevel.Warn, "failed to create symlink: ${cause.message}; switching to degraded mode")
        }
    }

    private fun checkStatus(response: Response, path: String) {
        if (response.status !in HttpStatus.OK until HttpStatus.MULTIPLE_CHOICES) throw statusError(response, path)
    }

    // a 416 answers a range past the end: the partial is stale, and a fresh try starts it over
    private fun statusError(response: Response, path: String): HubException =
        hubFailure(
            response,
            unauthorized = "access denied: $path",
            notFound = "file not found: $path",
            other = "HTTP ${response.status} for $path",
            alsoRetryable = setOf(HttpStatus.RANGE_NOT_SATISFIABLE),
        )

    private companion object {
        const val MAX_ATTEMPTS = 3
        const val RETRY_BACKOFF_MS = 2_000L
        const val MID_BODY_BYTES = 2L * 1024 * 1024
        const val BUFFER_BYTES = 1 shl 20

        // The length of an oid in hex: a large file's SHA-256, else Git's SHA-1 blob id.
        const val SHA256_HEX = 64
        const val SHA1_HEX = 40
    }
}
