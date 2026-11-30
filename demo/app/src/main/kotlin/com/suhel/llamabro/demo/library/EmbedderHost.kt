package com.suhel.llamabro.demo.library

import android.util.Log
import com.suhel.llamabro.DevicePolicy
import com.suhel.llamabro.LlamaBro
import com.suhel.llamabro.Model
import com.suhel.llamabro.ModelSource
import com.suhel.llamabro.ModelTask
import com.suhel.llamabro.hub.HfModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * What `LlamaBro.estimateFit` says of the embedder: whether it [fits] (null when the phone's memory can't be read),
 * the memory it needs at its smallest context, and what is free for it.
 */
data class EmbedderEstimate(val fits: Boolean?, val needBytes: Long, val budgetBytes: Long?)

/**
 * The chat model the embedder loads beside: its [name], and the memory to keep free for it, [reserveBytes]. That is 0
 * while it is in memory ([loaded]: the free memory the estimate reads already leaves it out) and its files' size while
 * it is not (the default model), so the embedder doesn't take the room the next chat needs.
 */
data class ChatBeside(val name: String, val reserveBytes: Long, val loaded: Boolean)

/** Whether the embedder fits beside the chat model. */
sealed interface EmbedderFit {
    data object Fits : EmbedderFit

    /**
     * It needs [needBytes]; [budgetBytes] are free (null: unknown) beside [beside] (null: no chat model), which is in
     * memory when [besideLoaded] and otherwise the default model, whose room is kept free for it. The three causes
     * have three remedies: unload it, choose another default, or none.
     */
    data class DoesNotFit(
        val beside: String?,
        val needBytes: Long,
        val budgetBytes: Long?,
        val besideLoaded: Boolean = false,
    ) : EmbedderFit
}

/** The embedder wasn't loaded: [fit] says what it needs and what is free. */
class EmbedderDoesNotFit(val fit: EmbedderFit.DoesNotFit) :
    Exception("the embedder needs ${fit.needBytes} bytes; ${fit.budgetBytes} are free beside ${fit.beside}")

/**
 * The embedding model's own host, beside the chat's `ModelHost` (one runtime holds both, F190): the embedder is small
 * and serves no chat, so it has no part in the chat host's one-model rule or its `served` hook. It loads with
 * `ModelTask.Embedding` under the chip Settings › Processor chose ([policy], the `DevicePolicy` a chat model loads
 * under, D72), after [fit] says it fits beside the chat model; a model whose fit is unknown loads. Each [use] leases
 * it; [idleMillis] after the last lease ends it is closed, with what [onClose] built on it, and the next use loads it
 * again. A use under another chip loads it again under that one once no use holds it.
 */
class EmbedderHost(
    private val llamaBro: LlamaBro,
    private val source: suspend (HfModel) -> ModelSource,
    private val policy: suspend () -> DevicePolicy,
    private val estimate: suspend (HfModel, DevicePolicy, reserveBytes: Long) -> EmbedderEstimate,
    private val beside: suspend () -> ChatBeside?,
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

    private val _refusals = MutableStateFlow(0)

    /** How many loads were refused for room: [fit] may have changed since it was last asked. */
    val refusals: StateFlow<Int> = _refusals.asStateFlow()

    private val closing = mutableListOf<suspend (Model) -> Unit>()

    /**
     * Runs [action] with each embedder as it is closed, before its memory goes and before [loaded] says so: what was
     * built on it (a library's index) is let go with it. It runs under the host's lock, so it must not use the host.
     */
    fun onClose(action: suspend (Model) -> Unit) {
        closing += action
    }

    /** Whether [key] fits beside the chat model now; one in memory fits. */
    suspend fun fit(key: HfModel): EmbedderFit {
        if (held?.key == key) return EmbedderFit.Fits
        return fitUnder(key, policy())
    }

    /**
     * Runs [block] with [key] loaded, loading it first when it isn't (or is, under another chip, and no use holds it).
     * @throws EmbedderDoesNotFit before a load, when the estimate says it doesn't fit; nothing is loaded.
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
        idle?.cancel()
        idle = null
        val wanted = policy()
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
        val fit = fitUnder(key, wanted)
        if (fit is EmbedderFit.DoesNotFit) {
            _refusals.update { it + 1 }
            throw EmbedderDoesNotFit(fit)
        }
        val model =
            llamaBro.loadModel(source(key)) {
                task = ModelTask.Embedding()
                devicePolicy = wanted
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

    private suspend fun fitUnder(key: HfModel, wanted: DevicePolicy): EmbedderFit {
        val chat = beside()
        val estimate =
            try {
                estimate(key, wanted, chat?.reserveBytes ?: 0)
            } catch (e: CancellationException) {
                throw e
            } catch (
                @Suppress("TooGenericExceptionCaught") e: Exception,
            ) {
                // an estimate that can't be made doesn't stop the load: the load itself says whether it fits
                Log.w("EmbedderHost", "no fit estimate: ${e.javaClass.simpleName}")
                return EmbedderFit.Fits
            }
        return if (estimate.fits == false) {
            EmbedderFit.DoesNotFit(chat?.name, estimate.needBytes, estimate.budgetBytes, chat?.loaded == true)
        } else {
            EmbedderFit.Fits
        }
    }

    private companion object {
        /** Two minutes unused, then its memory goes back to the chat. */
        const val IDLE_MILLIS = 120_000L
    }
}
