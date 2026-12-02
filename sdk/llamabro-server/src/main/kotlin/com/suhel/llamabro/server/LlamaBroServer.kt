package com.suhel.llamabro.server

import com.suhel.llamabro.Endpoint
import com.suhel.llamabro.InternalLlamaBroApi
import com.suhel.llamabro.spi.SERVER_SOCKETS
import com.suhel.llamabro.spi.socketTag
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import io.ktor.http.IllegalHeaderValueException
import io.ktor.server.application.Application
import io.ktor.server.application.ApplicationCall
import io.ktor.server.application.ApplicationCallPipeline
import io.ktor.server.application.call
import io.ktor.server.application.install
import io.ktor.server.cio.CIO
import io.ktor.server.cio.CIOApplicationEngine
import io.ktor.server.engine.EmbeddedServer
import io.ktor.server.engine.embeddedServer
import io.ktor.server.http.HttpRequestLifecycle
import io.ktor.server.request.httpMethod
import io.ktor.server.request.path
import io.ktor.server.response.header
import io.ktor.server.response.respondBytes
import io.ktor.server.response.respondText
import io.ktor.server.routing.get
import io.ktor.server.routing.routing
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.DelicateCoroutinesApi
import kotlinx.coroutines.GlobalScope
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray

private const val ALLOW_ORIGIN = "Access-Control-Allow-Origin"

// the list this server's preflight answer named before D215: upstream's `*` never covers Authorization (F203)
private const val ALLOW_HEADERS = "authorization, x-api-key, anthropic-version, content-type"
private const val STOP_TIMEOUT_MILLIS = 2_000L
private const val EVENT_BUFFER = 64
private val SERVICE_TYPES = listOf("_http._tcp", "_llamabro._tcp")

/**
 * llama-server's HTTP API in front of the models [models] serves, in this process: `GET /health`, `GET /v1/health`,
 * `GET /v1/models` and the model routes, and the unprefixed aliases upstream also registers (`/chat/completions`,
 * `/models`, `/audio/speech` and the rest), behind the key and CORS settings of [config]. With a key, only the two
 * health paths are open, and every OPTIONS request is answered blank before the key is looked at, whatever its path
 * ([D215](https://github.com/whyisitworking/llama-bro/blob/main/docs/decisions.md#d215),
 * [design](https://github.com/whyisitworking/llama-bro/blob/main/docs/design/server.md)).
 */
public class LlamaBroServer(private val config: ServerConfig, private val models: ServedModels) {
    private val mutableState = MutableStateFlow<ServerState>(ServerState.Stopped)
    private val mutableEvents =
        MutableSharedFlow<ServerEvent>(
            extraBufferCapacity = EVENT_BUFFER,
            onBufferOverflow = BufferOverflow.DROP_OLDEST,
        )
    private val lifecycle = Mutex()
    private var registrations: List<Registration> = emptyList()
    private var engine: EmbeddedServer<CIOApplicationEngine, CIOApplicationEngine.Configuration>? = null
    private val forwarding = Forwarding(models) { mutableEvents.tryEmit(it) }
    private val audioRoutes = AudioRoutes(models, { mutableEvents.tryEmit(it) }, forwarding::nextId)

    /** Where the server is; [ServerState.Serving] carries the bound port. */
    public val state: StateFlow<ServerState> = mutableState.asStateFlow()

    /** What the server did, for a request log. A slow collector misses the oldest events, never blocks a request. */
    public val events: SharedFlow<ServerEvent> = mutableEvents.asSharedFlow()

    /**
     * Binds and starts answering. A server already serving stays as it is: a second call does nothing. After [stop], or
     * a [ServerState.Failed], it can start again.
     *
     * [state] becomes [ServerState.Serving], or
     * [ServerState.Failed] if the bind fails.
     */
    @OptIn(DelicateCoroutinesApi::class, InternalLlamaBroApi::class)
    public suspend fun start() {
        lifecycle.withLock {
            if (engine != null) return
            mutableState.value = ServerState.Starting
            val server =
                // the scope the plain overload uses, with the listening socket and its connections tagged for the
                // network accounting StrictMode asks for (D240)
                GlobalScope.embeddedServer(
                    CIO,
                    host = config.host,
                    port = config.port,
                    parentCoroutineContext = socketTag(SERVER_SOCKETS),
                    module = { serve(config, models) },
                )
            try {
                server.startSuspend(wait = false)
                val port =
                    server.engine
                        .resolvedConnectors()
                        .first()
                        .port
                engine = server
                mutableState.value = ServerState.Serving(port)
                announce(port)
            } catch (e: CancellationException) {
                // this coroutine is cancelled; the stop must not be, or the engine stays bound with no one to stop it
                withContext(NonCancellable) { runCatching { server.stopSuspend(0, 0) } }
                mutableState.value = ServerState.Stopped
                throw e
            } catch (
                @Suppress("TooGenericExceptionCaught") e: Exception,
            ) {
                withContext(NonCancellable) { runCatching { server.stopSuspend(0, 0) } }
                withdraw()
                mutableState.value = ServerState.Failed(e)
            }
        }
    }

    /** Cancels the requests in flight and unbinds. A server that isn't running stays stopped. */
    public suspend fun stop() {
        lifecycle.withLock {
            withdraw()
            engine?.stopSuspend(0, STOP_TIMEOUT_MILLIS)
            engine = null
            mutableState.value = ServerState.Stopped
        }
    }

    // a network that refuses the registration leaves the server serving, unannounced: the module logs nothing
    private fun announce(port: Int) {
        val advertise = config.advertise ?: return
        val txt = mapOf("path" to "/v1", "auth" to if (config.apiKey == null) "none" else "key")
        val registry = runCatching { advertise.registry() }.getOrNull() ?: return
        // each one on its own, so one the network refuses does not leave the other registered and forgotten
        registrations =
            SERVICE_TYPES.mapNotNull { type ->
                runCatching { registry.register(advertise.name, type, port, txt) }.getOrNull()
            }
    }

    private fun withdraw() {
        registrations.forEach { runCatching { it.unregister() } }
        registrations = emptyList()
    }

    private fun Application.serve(config: ServerConfig, models: ServedModels) {
        val onRejected: (String, String, Int, String) -> Unit = { client, path, status, reason ->
            mutableEvents.tryEmit(ServerEvent.Rejected(client, path, status, reason))
        }
        // before the plugins below, no routing and no key check (D215), in upstream's order: Any echoes the Origin on
        // every reply, errors too, as upstream's pre-routing handler does, with an empty value when there is none;
        // every OPTIONS is answered blank; None refuses a cross-origin request with 403, before the key can
        intercept(ApplicationCallPipeline.Setup) {
            if (config.cors == Cors.Any) call.echoOrigin()
            if (call.request.httpMethod == HttpMethod.Options) {
                call.respondOptions()
                finish()
            } else if (config.cors == Cors.None && !call.sameOriginOnly(call.request.path() == "/")) {
                onRejected(
                    call.request.local.remoteAddress,
                    call.request.path(),
                    HttpStatusCode.Forbidden.value,
                    "cross-origin request",
                )
                call.respondError(HttpStatusCode.Forbidden, "Cross-origin request not allowed", ErrorType.PERMISSION)
                finish()
            }
        }
        // a client that hangs up cancels its call, so the model stops even while it has nothing to write (prefill)
        install(HttpRequestLifecycle) { cancelCallOnClose = true }
        // one throttle for the key and the pairing routes, for as long as this server runs
        val wrongKeys = config.throttle.takeIf { it.enabled && config.apiKey != null }?.let { WrongKeys(it.clock) }
        install(ApiKeyAuth) {
            apiKey = config.apiKey
            keyMatching = config.keyMatching
            this.wrongKeys = wrongKeys
            pairing = config.pairing != null
            this.onRejected = onRejected
        }
        val pairing =
            config.pairing?.let { approve ->
                // the approvals run on the application's scope, so a stop cancels them
                PairingRoutes(Pairings(approve, this, checkNotNull(config.apiKey)), wrongKeys, onRejected)
            }
        routing {
            pairing?.let { with(it) { pairing() } }
            // as upstream answers a load balancer's probe
            listOf("/health", "/v1/health").forEach { path ->
                get(path) { call.respondText("""{"status":"ok"}""", ContentType.Application.Json) }
            }
            routeTable.filter { it.endpoint == Endpoint.Models }.forEach { served ->
                get(served.path) { call.respondText(modelList(models.list()).toString(), ContentType.Application.Json) }
            }
            with(audioRoutes) { audio(config) }
            with(forwarding) { modelRoutes(config) }
        }
    }
}

/**
 * Echoes the request's `Origin` as `Access-Control-Allow-Origin`, empty when there is none, as upstream does. A value
 * Ktor refuses as a header (a control character) is left out, as upstream's httplib drops a field it finds invalid
 * (`set_header`, httplib.cpp), instead of failing the call with a 500.
 */
private fun ApplicationCall.echoOrigin() {
    try {
        response.header(ALLOW_ORIGIN, request.headers[HttpHeaders.Origin].orEmpty())
    } catch (_: IllegalHeaderValueException) {
        // no header
    }
}

/**
 * Upstream's answer to any OPTIONS request (server-http.cpp, the pre-routing handler, D215): a blank 200 with its
 * default CORS headers. The allowed headers are a list, not upstream's `*` (F203). Under [Cors.None] no origin is
 * allowed (none is set in the Setup step), as upstream's `localhost` does, so a browser still refuses the page.
 */
private suspend fun ApplicationCall.respondOptions() {
    response.header("Access-Control-Allow-Credentials", "true")
    response.header("Access-Control-Allow-Methods", "GET, POST, DELETE, OPTIONS")
    // not upstream's `*`: it never covers Authorization, and with credentials it is a literal name (F203)
    response.header("Access-Control-Allow-Headers", ALLOW_HEADERS)
    respondBytes(ByteArray(0), ContentType.Text.Html)
}

/** OpenAI's model list, as llama-server answers `GET /v1/models`. */
private fun modelList(listed: List<ServedModel>): JsonObject =
    buildJsonObject {
        put("object", "list")
        putJsonArray("data") {
            listed.forEach { model ->
                add(
                    buildJsonObject {
                        put("id", model.id)
                        put("object", "model")
                        put("created", model.created)
                        put("owned_by", "llamabro")
                    },
                )
            }
        }
    }
