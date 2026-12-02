package com.suhel.llamabro.demo.server

import android.util.Log
import com.suhel.llamabro.LlamaBroException
import com.suhel.llamabro.demo.data.MILLIS_PER_SECOND
import com.suhel.llamabro.demo.data.SettingsRepository
import com.suhel.llamabro.demo.data.loadConfig
import com.suhel.llamabro.demo.data.settings.LoadConfig
import com.suhel.llamabro.demo.models.NotOnPhone
import com.suhel.llamabro.demo.runtime.HostState
import com.suhel.llamabro.demo.runtime.ModelHost
import com.suhel.llamabro.hub.HfModel
import com.suhel.llamabro.server.Advertise
import com.suhel.llamabro.server.Cors
import com.suhel.llamabro.server.KeyMatching
import com.suhel.llamabro.server.LlamaBroServer
import com.suhel.llamabro.server.Pairing
import com.suhel.llamabro.server.PairingRequest
import com.suhel.llamabro.server.ServerConfig
import com.suhel.llamabro.server.ServerState
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** Where server mode is (docs/design/server.md §3), and the [model] it serves from the start of its load. */
sealed interface ServingState {
    val model: HfModel? get() = null

    data object Off : ServingState

    /** [model] is loading: [progress] is ModelHost's, 0 to 1, once the load reports any. */
    data class Starting(override val model: HfModel, val progress: Float? = null) : ServingState

    /** Answering on [port] (every network the phone is on) with [model], loaded with [slots] requests at once. */
    data class Serving(override val model: HfModel, val port: Int, val slots: Int) : ServingState

    /** Not serving, because of [cause]; the exception's own text stays out of it. */
    data class Failed(val cause: ServingFailure) : ServingState
}

/** Why a start, or a new key's restart, didn't end in serving. */
enum class ServingFailure {
    /** The model needs more memory than is free. */
    NotEnoughMemory,

    /** The model was removed since it was chosen. */
    NotOnPhone,

    /** The model didn't load for any other reason. */
    LoadFailed,

    /** No port could be bound. */
    NoPort,

    /** Anything else: the settings or the key couldn't be read, say. */
    Other,
}

/**
 * Server mode: serves one model to the computers on the Wi-Fi with `llamabro-server`, on [port] (any free one when it
 * is taken), always behind the [keys]' key, with CORS open so a laptop's browser (`npx llama-chat`) can call it, and
 * announced through [advertise]. From [start] to [stop] it holds a [ModelHost] lease on the model, so the model stays
 * loaded; a chat on the same model shares it, and a chat that would switch to another asks first ([blocksSwitch]).
 * Calls are taken one at a time; [stop] cancels a start still loading. A computer can pair from its browser: the
 * server asks this mode ([Pairing]), which puts each request in front of the person ([pairing], [answerPairing]).
 * [onStopped] runs once the server is off and [served] is cleared, after a [stop] or a start that failed (not after a
 * key renewal's restart): the app uses it to unload the model when nothing else uses it.
 */
class ServerMode(
    private val host: ModelHost,
    private val settings: SettingsRepository,
    private val keys: ServerKey,
    private val scope: CoroutineScope,
    private val port: Int = DEFAULT_PORT,
    private val advertise: Advertise? = null,
    private val clock: () -> Long = System::currentTimeMillis,
    private val approvals: PairingApprovals = PairingApprovals(),
    private val onStopped: suspend () -> Unit = {},
    /** The address the server binds; every one by default. A test points it at one the phone doesn't have. */
    private val bindAddress: () -> String = { ANY_ADDRESS },
) : Pairing by approvals {
    private val _state = MutableStateFlow<ServingState>(ServingState.Off)
    val state: StateFlow<ServingState> = _state.asStateFlow()

    private val _served = MutableStateFlow<HfModel?>(null)

    /** The model being served, from the start of its load to [stop] or a failure; null when off. */
    val served: StateFlow<HfModel?> = _served.asStateFlow()

    private val book = ServerLog(clock)

    /** The requests served and refused, newest first, at most 200 of them in lines. */
    val log: StateFlow<RequestLog> = book.log

    /** The computer asking to pair now, for the dialog and the notification; null when none asks. */
    val pairing: StateFlow<PairingRequest?> = approvals.shown

    /** The person's answer to [request], the one [pairing] shows; a stop or a restart cancels the questions. */
    fun answerPairing(request: PairingRequest, approved: Boolean) = approvals.answer(request, approved)

    /** start, stop and renew, one at a time. */
    private val control = Mutex()
    private var starting: Deferred<Unit>? = null
    private var session: Session? = null

    /** [models] answers every request from [lease]'s model, through each server [running] in turn (a renew rebinds). */
    private class Session(
        val lease: ModelHost.Lease,
        val model: HfModel,
        val models: HostServedModels,
        var running: Running,
    )

    private class Running(val server: LlamaBroServer, val log: Job, val port: Int)

    fun isServing(model: HfModel): Boolean = _served.value == model

    /** Whether a chat choosing [to] must first ask to stop serving: another model than the one served. */
    fun blocksSwitch(to: HfModel): Boolean = _served.value.let { it != null && it != to }

    /**
     * Loads [model] with [slots] requests at once (1, 2 or 4) on the chip chosen in Settings › Processor and the
     * context in Settings › Inference (D157), and serves it; returns once it serves or failed ([state]). A server
     * already on stops first.
     */
    suspend fun start(model: HfModel, slots: Int) {
        require(slots in SLOTS) { "slots $slots is not one of $SLOTS" }
        val work =
            control.withLock {
                shutDown()
                become(ServingState.Starting(model))
                scope.async(start = CoroutineStart.UNDISPATCHED) { open(model, slots) }.also { starting = it }
            }
        work.join()
        if (_state.value is ServingState.Failed) notifyStopped()
    }

    /**
     * Stops answering (requests in flight are cancelled) and releases the model; cancels a start still loading. Then
     * [onStopped] runs, which unloads the model right away unless a chat turn is generating from it (D164): that one
     * finishes first, and the idle release (leaving the app, Keep loaded) frees the model later.
     */
    suspend fun stop() {
        control.withLock { shutDown() }
        notifyStopped()
    }

    /** [onStopped], which never breaks stopping: a failure is logged, a cancellation passes. */
    private suspend fun notifyStopped() {
        try {
            onStopped()
        } catch (e: CancellationException) {
            throw e
        } catch (
            @Suppress("TooGenericExceptionCaught") e: Exception,
        ) {
            Log.w("ServerMode", "could not unload after stopping: ${e.javaClass.simpleName}")
        }
    }

    /**
     * A new key ([ServerKey.renew]); a running server restarts with it, which drops the clients connected with the old
     * one. Returns the new key.
     */
    suspend fun renewKey(): String {
        var unbound = false
        val key =
            control.withLock {
                starting?.join()
                val key = keys.renew()
                val current = session ?: return@withLock key
                withContext(NonCancellable) { current.running.close() }
                val running = bind(current.model, current.lease.config.slots, current.models, key)
                if (running == null) {
                    withContext(NonCancellable) { current.models.drained() }
                    current.lease.release()
                    // bind failed through fail(), which cleared what is served
                    session = null
                    unbound = true
                } else {
                    current.running = running
                }
                key
            }
        // after the lock, like stop's: a model nothing serves any more is unloaded unless a chat uses it
        if (unbound) notifyStopped()
        return key
    }

    private suspend fun shutDown() {
        starting?.cancelAndJoin()
        starting = null
        session?.let { current ->
            withContext(NonCancellable) {
                current.running.close()
                // the stop cancelled the requests in flight; the model stays leased until each has let go of it
                current.models.drained()
            }
            current.lease.release()
        }
        session = null
        become(ServingState.Off)
    }

    private suspend fun open(model: HfModel, slots: Int) {
        var lease: ModelHost.Lease? = null
        try {
            val config =
                settings.settings
                    .first()
                    .loadConfig
                    .copy(slots = slots)
            lease = load(model, config) ?: return
            val models = HostServedModels(lease.model, model, clock() / MILLIS_PER_SECOND)
            val running = bind(model, lease.config.slots, models, keys.current())
            if (running == null) {
                lease.release()
            } else {
                session = Session(lease, model, models, running)
            }
        } catch (e: CancellationException) {
            lease?.release()
            throw e
        } catch (
            @Suppress("TooGenericExceptionCaught") e: Exception,
        ) {
            // a read of the settings or the key failed: the state says so rather than staying Starting
            lease?.release()
            fail(ServingFailure.Other, e)
        }
    }

    /**
     * [model] held under [config]; null, with [state] failed, when it doesn't load. The progress runs beside the hold,
     * not around it: nothing suspends between the hold returning its lease and [open] keeping it, so a stop landing
     * then can't drop the lease and pin the model.
     */
    private suspend fun load(model: HfModel, config: LoadConfig): ModelHost.Lease? {
        val progress = scope.launch(start = CoroutineStart.UNDISPATCHED) { showLoadProgress(model) }
        return try {
            host.hold(model, config)
        } catch (e: CancellationException) {
            throw e
        } catch (
            @Suppress("TooGenericExceptionCaught") e: Exception, // any load failure ends serving with its reason
        ) {
            fail(loadFailure(e), e)
            null
        } finally {
            progress.cancel()
        }
    }

    private fun loadFailure(error: Exception): ServingFailure =
        when {
            error is LlamaBroException.ModelLoadFailed &&
                error.reason == LlamaBroException.ModelLoadFailed.Reason.InsufficientMemory -> {
                ServingFailure.NotEnoughMemory
            }

            error is NotOnPhone -> {
                ServingFailure.NotOnPhone
            }

            else -> {
                ServingFailure.LoadFailed
            }
        }

    /** ModelHost's load progress for [model], as [ServingState.Starting]'s, until cancelled. */
    private suspend fun showLoadProgress(model: HfModel) {
        host.state.collect { hosted ->
            if (hosted is HostState.Waking && hosted.key == model) {
                _state.update { if (it is ServingState.Starting) it.copy(progress = hosted.progress) else it }
            }
        }
    }

    /**
     * A server for [models] on [port], or on any free one when that fails, with its events going to the log; null,
     * with [state] failed, when neither binds.
     */
    private suspend fun bind(model: HfModel, slots: Int, models: HostServedModels, key: String): Running? {
        var error: Throwable? = null
        for (candidate in listOf(port, 0).distinct()) {
            val server = LlamaBroServer(serverConfig(candidate, key), models)
            // subscribed before the server starts, so its first request is not missed
            val log = scope.launch(start = CoroutineStart.UNDISPATCHED) { server.events.collect(book::record) }
            try {
                server.start()
            } catch (e: CancellationException) {
                log.cancel()
                throw e
            }
            when (val bound = server.state.value) {
                is ServerState.Serving -> {
                    become(ServingState.Serving(model, bound.port, slots))
                    return Running(server, log, bound.port)
                }

                is ServerState.Failed -> {
                    error = bound.reason
                }

                else -> {
                    Unit
                }
            }
            log.cancel()
        }
        fail(ServingFailure.NoPort, error)
        return null
    }

    private fun serverConfig(port: Int, key: String) =
        ServerConfig {
            host = bindAddress()
            this.port = port
            apiKey = key
            // the key is typed on a laptop: case, spaces and dashes don't matter (D173)
            keyMatching = KeyMatching.Typable
            cors = Cors.Any
            advertise = this@ServerMode.advertise
            // a laptop's browser asks for the key at the server's address, and the person approves it here (D174)
            pairing = this@ServerMode
        }

    /** Not serving because of [cause]. Only [error]'s class is logged: its text can hold a path or a model's name. */
    private fun fail(cause: ServingFailure, error: Throwable?) {
        Log.w("ServerMode", "not serving: $cause, ${error?.javaClass?.simpleName}")
        become(ServingState.Failed(cause))
    }

    // the one write of both: [served] is the state's model, so the two never disagree
    private fun become(next: ServingState) {
        _served.value = next.model
        _state.value = next
    }

    private suspend fun Running.close() {
        server.stop()
        log.cancel()
        book.forgetOpen()
    }

    companion object {
        /** llama-server's own port. */
        const val DEFAULT_PORT = 8080
        val SLOTS = setOf(1, 2, 4)
        private const val ANY_ADDRESS = "0.0.0.0"
    }
}
