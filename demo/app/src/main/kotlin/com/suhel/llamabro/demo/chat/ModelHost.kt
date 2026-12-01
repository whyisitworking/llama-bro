package com.suhel.llamabro.demo.chat

import android.util.Log
import com.suhel.llamabro.LlamaBro
import com.suhel.llamabro.LoadProgress
import com.suhel.llamabro.Model
import com.suhel.llamabro.ModelSource
import com.suhel.llamabro.demo.data.settings.LoadConfig
import com.suhel.llamabro.demo.models.ModelInUse
import com.suhel.llamabro.hub.HfModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.transformLatest
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.concurrent.atomic.AtomicBoolean

sealed interface HostState {
    data object Idle : HostState

    /**
     * [progress] is the SDK's load progress, 0 to 1, once it has reported any; null before. [outgoing] is the model
     * this load replaces while it is still in memory: the load waits for its reply to end before closing it.
     */
    data class Waking(val key: HfModel, val progress: Float? = null, val outgoing: Ready? = null) : HostState

    /**
     * [config] is what it was loaded under: the chip choice (D72) and the context length. Where it runs and the context
     * picked are in its `loadReport`.
     */
    data class Ready(val key: HfModel, val model: Model, val config: LoadConfig) : HostState

    /**
     * [error] is a `LlamaBroException` (a refused load, with its reason), a `HubException` from the hub's source, or
     * `NotOnPhone` for a model deleted since it was chosen.
     */
    data class Failed(val key: HfModel, val error: Exception) : HostState
}

/**
 * Owns the one loaded model. `hold` of another key, or of the same key under another [LoadConfig] (D72), closes the
 * current model before the next one loads, so two are never in memory together and a model loaded for an old choice
 * is not reused; concurrent `hold` of one key share one load. Each `hold` is a [Lease] its turn releases when it ends,
 * and a model is closed only once its leases are all released: a load that replaces it waits for them (the wake line
 * shows meanwhile), so a model is never closed under a reply streaming from it. A turn that runs beside another passes
 * `keepConfig`, so it shares the load in use whatever its config rather than waiting. Every load waits for the one
 * before it to close, whether it was replaced or released, so a [release] that waits for a reply still keeps the next
 * load out of memory until that reply ends. The load sets the config's `DevicePolicy` and `ContextSize` and leaves the
 * rest to the SDK: `Speculative` is not set (demo design §3). [source] names a model's files: the app passes the hub's
 * installed copy (`hub.model`, D64, which never downloads here); tests pass their own.
 */
class ModelHost(
    private val llamaBro: LlamaBro,
    private val source: suspend (HfModel) -> ModelSource,
    private val scope: CoroutineScope,
) : ModelInUse {
    // engine's own source: the load state machine
    private val _state = MutableStateFlow<HostState>(HostState.Idle)
    val state: StateFlow<HostState> = _state.asStateFlow()

    private val lock = Mutex()

    /** How many removals of each model are under way ([removing]): [hold] starts no load of
     * one. One begins under [lock], so a [hold] that holds it sees every removal begun. */
    private val removals = MutableStateFlow<Map<HfModel, Int>>(emptyMap())

    @Volatile private var current: Load? = null

    /**
     * The last load started, `current` or not: the next load waits for it to close, and through it for every load
     * before (each one's `closed` waits for its predecessor's).
     */
    private var newest: Load? = null

    private inner class Load(
        val key: HfModel,
        val config: LoadConfig,
        @Volatile var previous: Load?,
    ) {
        @Volatile var model: Model? = null

        @Volatile var failed = false

        /**
         * The leases on this load not yet released; taken under the host's lock, and only while it is `current`. The
         * host's own source: leases are taken and released here.
         */
        val holders = MutableStateFlow(0)

        /**
         * Whether this load is [key] under [config] (or under any config, with [anyConfig]) and didn't fail: `hold`
         * then shares it.
         */
        fun serves(key: HfModel, config: LoadConfig, anyConfig: Boolean): Boolean =
            this.key == key && (anyConfig || this.config.serves(config)) && !failed

        val result: Deferred<Result<Model>> = scope.async(start = CoroutineStart.LAZY) { run() }

        /**
         * Closes this load's model once its load has ended and its leases are released; started by the first `retire`,
         * so a load that replaces it and a [release] close it once between them. Not a child of the host's scope: the
         * app's `close` cancels that scope first and then releases the model, which must still close. Started only once
         * this load is no longer `current`, and complete only once every load before it is closed too.
         */
        val closed: Deferred<Unit> =
            scope.async(NonCancellable, start = CoroutineStart.LAZY) {
                try {
                    result.join()
                    holders.first { it == 0 }
                    model?.let { open ->
                        try {
                            open.closeAndJoin()
                        } catch (
                            @Suppress("TooGenericExceptionCaught") e: Exception,
                        ) {
                            // a close that fails must not block every later load; the SDK has let go of what it could
                            Log.w("ModelHost", "close failed: ${e.javaClass.simpleName}")
                        }
                        _state.update { s ->
                            if (s is HostState.Waking && s.outgoing?.model === open) s.copy(outgoing = null) else s
                        }
                    }
                } finally {
                    previous?.closed?.await()
                    previous = null // the chain of closed loads is not kept
                }
            }

        /** The first load from this one back (each waits for the one before) that is [key] and not yet closed. */
        fun closingFor(key: HfModel): Load? =
            generateSequence(this) { it.previous }
                .takeWhile { !it.closed.isCompleted }
                .firstOrNull { it.key == key }

        /** This load as the model in memory, for the wake line's [HostState.Waking.outgoing]; null once it closes. */
        fun asReady(): HostState.Ready? =
            model?.takeIf { !closed.isCompleted }?.let { HostState.Ready(key, it, config) }

        private suspend fun run(): Result<Model> {
            previous?.let { retire(it) }
            // replaced while it waited, and no turn holds it (none can now): loading it would only close it again
            if (current !== this && holders.value == 0) {
                failed = true
                return Result.failure(CancellationException("replaced before it loaded"))
            }
            return try {
                val loaded =
                    llamaBro.loadModel(
                        source(key),
                        // the load bar under the top bar, from the load's own phase: an installed copy is not fetched
                        // (D64); a value that arrives after the load ended changes nothing
                        onProgress = { progress ->
                            if (current === this@Load && progress is LoadProgress.Loading) {
                                _state.update { s ->
                                    if (s is HostState.Waking &&
                                        s.key == key
                                    ) {
                                        s.copy(progress = progress.fraction)
                                    } else {
                                        s
                                    }
                                }
                            }
                        },
                    ) {
                        devicePolicy = config.policy
                        contextSize = config.context
                        parallelSlots = config.slots
                    }
                model = loaded
                if (current === this) _state.value = HostState.Ready(key, loaded, config)
                Result.success(loaded)
            } catch (e: CancellationException) {
                throw e
            } catch (
                @Suppress("TooGenericExceptionCaught") e: Exception,
            ) {
                failed = true
                if (current === this) _state.value = HostState.Failed(key, e)
                Result.failure(e)
            }
        }
    }

    /**
     * A model in use, and the config it was loaded under. It stays open until [release], which the turn that holds it
     * calls when it ends; a second release does nothing.
     */
    class Lease internal constructor(
        val model: Model,
        val config: LoadConfig,
        private val holders: MutableStateFlow<Int>,
    ) {
        private val released = AtomicBoolean(false)

        fun release() {
            if (released.compareAndSet(false, true)) holders.update { it - 1 }
        }
    }

    /** [hold]'s model alone, its lease released at once: the model may be closed by the next `hold` of another key. */
    suspend fun use(key: HfModel, config: LoadConfig, keepConfig: () -> Boolean = { false }): Model =
        hold(key, config, keepConfig).also { it.release() }.model

    /**
     * The model for [key] under [config], loading it (and closing the one in use) when needed. When [keepConfig] says
     * so, a load of [key] under another config is shared rather than replaced: another turn may be streaming from it.
     * It is asked under the host's lock, so it sees every turn that started before. A load that replaces one still
     * leased waits for its leases before closing it, and one of a model being removed waits for that to end
     * ([removing]): a caller must not hold [key] already, or each could wait for the other. The caller releases the
     * lease when its turn ends; on a throw (what the load threw, or a cancel while waiting) there is no lease to
     * release.
     */
    suspend fun hold(key: HfModel, config: LoadConfig, keepConfig: () -> Boolean = { false }): Lease {
        var chosen = leasedLoad(key, config, keepConfig)
        while (chosen == null) {
            removals.first { key !in it }
            chosen = leasedLoad(key, config, keepConfig)
        }
        val load: Load = chosen
        var leased = false
        try {
            val lease = Lease(load.result.await().getOrThrow(), load.config, load.holders)
            leased = true
            return lease
        } finally {
            if (!leased) load.holders.update { it - 1 }
        }
    }

    /** The load that answers a [hold], with a lease on it counted; null while [key] is being removed. */
    private suspend fun leasedLoad(key: HfModel, config: LoadConfig, keepConfig: () -> Boolean): Load? =
        lock.withLock {
            if (key in removals.value) return null
            val existing = current
            val chosen =
                if (existing != null && existing.serves(key, config, keepConfig())) {
                    existing
                } else {
                    val previous = newest
                    val outgoing = previous?.asReady() ?: (_state.value as? HostState.Waking)?.outgoing
                    _state.value = HostState.Waking(key, outgoing = outgoing)
                    startLoad(key, config, previous)
                }
            chosen.also { it.holders.update { n -> n + 1 } }
        }

    /**
     * Runs [block] on [key]'s model for as long as it stays the one in use; never loads it. Null, with [block] not run
     * or cancelled, when the model isn't loaded or leaves: a [release], a [close] and a load that replaces it each
     * change [state] before they wait for the leases, so a borrower never keeps them waiting beyond its own
     * cancellation, as a [Lease] would (F195). A closed model's object never comes back, so a reload isn't mistaken
     * for it.
     */
    @OptIn(ExperimentalCoroutinesApi::class)
    suspend fun <T> borrow(key: HfModel, block: suspend (Model) -> T): T? {
        val load =
            lock.withLock {
                current
                    ?.takeIf { it.key == key && it.model != null }
                    ?.also { it.holders.update { n -> n + 1 } }
            } ?: return null
        try {
            return state
                .map { (it as? HostState.Ready)?.model }
                .distinctUntilChanged()
                .map { it === load.model }
                .transformLatest { inUse -> emit(if (inUse) load.model?.let { block(it) } else null) }
                .first()
        } finally {
            load.holders.update { it - 1 }
        }
    }

    /**
     * Closes the model in use, if any, and waits until its memory is free, along with any model still closing; false,
     * closing nothing, when [busy] says a turn holds it. [busy] is asked under the host's lock, as `hold`'s
     * `keepConfig` is. A model still leased is closed once its leases are released, and this waits for that too.
     */
    suspend fun release(busy: () -> Boolean = { false }): Boolean {
        val last =
            lock.withLock {
                if (busy()) return false
                current = null
                _state.value = HostState.Idle
                newest
            } ?: return true
        retire(last)
        return true
    }

    /**
     * [delete] runs once no reply streams from [key] and it is closed ([close]), and no [hold] of it starts a load
     * from before the close until [delete] ends. Other models load as usual.
     */
    override suspend fun <T> removing(key: HfModel, delete: suspend () -> T): T {
        lock.withLock { removals.update { it + (key to it.getOrDefault(key, 0) + 1) } }
        try {
            close(key)
            return delete()
        } finally {
            // atomic, with no lock to wait for: a cancelled removal must still let the model load again
            removals.update { now ->
                val left = now.getValue(key) - 1
                if (left > 0) now + (key to left) else now - key
            }
        }
    }

    /**
     * Makes sure [key] is not in memory and waits until it is closed: the model in use is released as [release] does;
     * a model a load waits to replace, or one still closing, is left to close when its reply ends, and the load in use
     * goes on.
     */
    private suspend fun close(key: HfModel) {
        val target =
            lock.withLock {
                val existing = current
                if (existing?.key == key) {
                    current = null
                    _state.value = HostState.Idle
                    newest
                } else {
                    (if (existing != null) existing.previous else newest)?.closingFor(key)
                }
            } ?: return
        retire(target)
    }

    private fun startLoad(key: HfModel, config: LoadConfig, previous: Load?): Load {
        val load = Load(key, config, previous)
        current = load
        newest = load
        load.result.start() // after `current` is set: the load publishes its state only while it is `current`
        return load
    }

    private suspend fun retire(load: Load) = load.closed.await()
}
