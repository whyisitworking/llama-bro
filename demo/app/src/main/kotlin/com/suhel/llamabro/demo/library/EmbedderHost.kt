package com.suhel.llamabro.demo.library

import com.suhel.llamabro.DevicePolicy
import com.suhel.llamabro.LlamaBro
import com.suhel.llamabro.Model
import com.suhel.llamabro.ModelSource
import com.suhel.llamabro.ModelTask
import com.suhel.llamabro.hub.HfModel
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * The embedding model's own host, beside the chat's `ModelHost` (one runtime holds both, F190): the embedder is small
 * and serves no chat, so it has no part in the chat host's one-model rule or its `served` hook. It loads with
 * `ModelTask.Embedding` under the chip Settings › Processor chose ([policy], the `DevicePolicy` a chat model loads
 * under, D72), whatever memory is free (D230): only a load that fails keeps it out. Each [use] leases it; [idleMillis]
 * after the last lease ends it is closed, with what [onClose] built on it, and the next use loads it again. A use under
 * another chip loads it again under that one once no use holds it.
 */
class EmbedderHost(
    private val llamaBro: LlamaBro,
    private val source: suspend (HfModel) -> ModelSource,
    private val policy: suspend () -> DevicePolicy,
    private val scope: CoroutineScope,
    private val idleMillis: Long = IDLE_MILLIS,
) {
    private class Held(val key: HfModel, val policy: DevicePolicy, val model: Model) {
        var holders = 0
    }

    private val lock = Mutex()
    private var held: Held? = null
    private var idle: Job? = null

    // the host's own source: which embedder is in memory
    private val _loaded = MutableStateFlow<HfModel?>(null)

    /** The embedder in memory, or null. */
    val loaded: StateFlow<HfModel?> = _loaded.asStateFlow()

    private val _inUse = MutableStateFlow(false)

    /**
     * Whether a use holds the embedder now (an import, a rebuild, a search or a chat's turn): its file is then not
     * to be deleted. A loaded embedder nobody holds is let go by [release].
     */
    val inUse: StateFlow<Boolean> = _inUse.asStateFlow()

    private val closing = mutableListOf<suspend (Model) -> Unit>()

    /**
     * Runs [action] with each embedder as it is closed, before its memory goes and before [loaded] says so: what was
     * built on it (a library's index) is let go with it. It runs under the host's lock, so it must not use the host.
     */
    fun onClose(action: suspend (Model) -> Unit) {
        closing += action
    }

    /**
     * Runs [block] with [key] loaded, loading it first when it isn't (or is, under another chip, and no use holds it).
     */
    suspend fun <T> use(key: HfModel, block: suspend (Model) -> T): T {
        val lease = lock.withLock { take(key) }
        try {
            return block(lease.model)
        } finally {
            withContext(NonCancellable) { lock.withLock { end(lease) } }
        }
    }

    /** Closes the embedder now unless a use holds it. */
    suspend fun release() {
        lock.withLock {
            idle?.cancel()
            idle = null
            held?.takeIf { it.holders == 0 }?.let { close(it) }
        }
    }

    /**
     * Runs [block], the deletion of the embedder's file, with the embedder let go and no use able to hold it until
     * [block] ends: one operation under the host's lock, so a use that asks in the gap between letting it go and
     * deleting the file waits for the deletion, and then finds no file. Null, running nothing and letting nothing
     * go, when a use holds the embedder now (an import, a rebuild, a search, a chat's turn).
     */
    suspend fun <T> removing(block: suspend () -> T): T? =
        lock.withLock {
            val current = held
            if (current != null && current.holders > 0) return null
            idle?.cancel()
            idle = null
            current?.let { close(it) }
            block()
        }

    // under the lock
    private suspend fun take(key: HfModel): Held {
        // read first: a chip that can't be read leaves the idle timer to let the embedder go
        val wanted = policy()
        idle?.cancel()
        idle = null
        val current = held
        val lease =
            when {
                current != null && current.key == key && (current.policy == wanted || current.holders > 0) -> {
                    current
                }

                else -> {
                    check((current?.holders ?: 0) == 0) { "another embedder is in use" }
                    current?.let { close(it) }
                    load(key, wanted)
                }
            }
        lease.holders++
        _inUse.value = true
        return lease
    }

    // under the lock
    private fun end(lease: Held) {
        lease.holders--
        _inUse.value = (held?.holders ?: 0) > 0
        if (lease.holders == 0 && held === lease) {
            idle =
                scope.launch {
                    delay(idleMillis)
                    lock.withLock { if (held === lease && lease.holders == 0) close(lease) }
                }
        }
    }

    private suspend fun load(key: HfModel, wanted: DevicePolicy): Held {
        val model =
            llamaBro.loadModel(source(key)) {
                task = ModelTask.Embedding()
                devicePolicy = wanted
                // a chat's prompt cache, which no embedding asks for
                ramCacheMib = 0
            }
        return Held(key, wanted, model).also {
            held = it
            _loaded.value = key
        }
    }

    private suspend fun close(lease: Held) {
        held = null
        closing.forEach { it(lease.model) }
        _loaded.value = null
        lease.model.closeAndJoin()
    }

    private companion object {
        /** Two minutes unused, then its memory goes back to the chat. */
        const val IDLE_MILLIS = 120_000L
    }
}
