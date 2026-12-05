package com.suhel.llamabro.demo.ui.server

import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.suhel.llamabro.demo.models.Format
import com.suhel.llamabro.demo.models.LibraryModel
import com.suhel.llamabro.demo.models.Names
import com.suhel.llamabro.demo.models.forChat
import com.suhel.llamabro.demo.server.RequestLog
import com.suhel.llamabro.demo.server.ServerKey
import com.suhel.llamabro.demo.server.ServerMode
import com.suhel.llamabro.demo.server.ServingFailure
import com.suhel.llamabro.demo.server.ServingState
import com.suhel.llamabro.demo.server.Thermal
import com.suhel.llamabro.demo.text.DOT
import com.suhel.llamabro.demo.text.UiText
import com.suhel.llamabro.demo.text.asUiText
import com.suhel.llamabro.demo.ui.WhileOnScreen
import com.suhel.llamabro.hub.HfModel
import com.suhel.llamabro.server.PairingRequest
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.io.IOException
import java.time.ZoneId
import java.util.Locale

/** Server mode as the Server page reads and drives it: [ServerMode] in the app, a fake in the tests. */
interface ServerControl {
    /** Where serving is, with the model it serves or is loading ([ServingState.model]). */
    val state: StateFlow<ServingState>
    val log: Flow<RequestLog>

    /** The key clients send, the person's own (D249); null until they type one. */
    val key: Flow<String?>

    suspend fun start(model: HfModel, slots: Int)

    suspend fun stop()

    /** Keeps the person's own key; an [IOException] when the settings refuse it. */
    suspend fun setKey(key: String)

    /** The computer asking to pair now; null when none asks. */
    val pairing: Flow<PairingRequest?>

    /** The person's answer to [request]. */
    fun answerPairing(request: PairingRequest, approved: Boolean)
}

/** What the page says about the phone: its Wi-Fi [addresses], whether it is [charging], and its [thermal] state. */
class PhoneFacts(val addresses: Flow<List<String>>, val charging: Flow<Boolean>, val thermal: Flow<Thermal?>)

/** The Server page in each of the design's states (docs/design/server.md §3). */
sealed interface ServerPage {
    /**
     * Not serving: the downloaded [models], the one [chosen] (null with none), the [slots] to load it with, and the
     * [key] in its field (the one kept, until the person types another; D249). [keyNotSaved] when the last start
     * couldn't keep the key typed. Serving starts with a model and a key.
     */
    data class Off(
        val models: List<ServeChoice>,
        val chosen: HfModel?,
        val slots: Int,
        val key: String = "",
        val keyNotSaved: Boolean = false,
        val slotChoices: List<Int> = ServerMode.SLOTS.sorted(),
    ) : ServerPage {
        val canStart: Boolean get() = chosen != null && key.isNotBlank()
    }

    /** [name] is loading; [progress] is the load's, 0 to 1, once it reports any. */
    data class Starting(val name: String, val progress: Float?) : ServerPage

    /**
     * [name] answers at each of [urls] (none when the phone has no Wi-Fi address); [busy] of its [slots] answer a
     * request now. [asked] is whether any request has come and [speed] the last one's that wrote anything; [heat] is
     * the phone's thermal state.
     */
    data class Serving(
        val name: String,
        val urls: List<String>,
        val key: KeyView,
        val slots: Int,
        val busy: Int,
        val asked: Boolean,
        val speed: String?,
        val heat: UiText?,
        val charging: Boolean,
        val log: List<LogRow>,
        val snippets: List<SnippetView>,
    ) : ServerPage

    /** Serving didn't start because of [cause]. */
    data class Failed(val cause: ServingFailure) : ServerPage
}

/**
 * The docked view (docs/design/server.md §3): [Ended] once serving has, so the view goes back; else [Showing] what a
 * glance wants. [asked][Showing.asked] is whether any request has come; [speed][Showing.speed] is the tokens per
 * second of the last one that wrote something, null before any has; [last][Showing.last] is the newest finished
 * request, null before any; [heat][Showing.heat] and [url][Showing.url] are null when the phone gives none.
 */
sealed interface Docked {
    data object Ended : Docked

    data class Showing(
        val asked: Boolean,
        val speed: String?,
        val busy: UiText,
        val heat: UiText?,
        val last: String?,
        val url: String?,
    ) : Docked
}

/**
 * A computer asking to pair, as its dialog shows it: the [code] its page shows, and [client], its address with its
 * system and browser when the user agent names them ("192.168.1.12 · Mac · Chrome").
 */
data class Approval(val code: String, val client: String, val request: PairingRequest)

/**
 * A downloaded model the server can serve: its [name], and the quantisation telling its files apart with the one size
 * Models says (the file and its image reader).
 */
data class ServeChoice(val key: HfModel, val name: String, val detail: UiText)

/**
 * The key as its row shows it ([shown]: masked unless [revealed]) and as Copy puts it on the clipboard ([copy]).
 */
data class KeyView(val shown: String, val copy: String, val revealed: Boolean)

/** A connect snippet as its tab shows it (the key masked unless revealed) and as Copy copies it, key and all. */
data class SnippetView(val tool: ConnectTool, val shown: String, val copy: String)

/**
 * The Server page's state, derived from server mode, the library and the phone; the person's choices (the model, the
 * slots, the key typed, the key shown) are its only inputs. Start and stop run on [background], the app's scope, so
 * leaving the page never cancels them halfway.
 */
class ServerViewModel(
    private val server: ServerControl,
    library: Flow<List<LibraryModel>>,
    phone: PhoneFacts,
    private val background: CoroutineScope,
    private val zone: ZoneId = ZoneId.systemDefault(),
    private val locale: Locale = Locale.getDefault(),
) : ViewModel() {
    // only chat models are served from here: the Library's embedder is the Library's ([forChat])
    private val chatModels = library.map { it.forChat() }

    // the person's input
    private val chosen = MutableStateFlow<HfModel?>(null)
    private val slots = MutableStateFlow(1)

    // what the person typed in the key's field; null shows the key kept
    private val typedKey = MutableStateFlow<String?>(null)
    private val keyNotSaved = MutableStateFlow(false)

    // kept for the serving session it was made in: another session starts masked
    private val revealedIn = MutableStateFlow<ServingState.Serving?>(null)

    private class Choices(
        val chosen: HfModel?,
        val slots: Int,
        val revealedIn: ServingState.Serving?,
        val typedKey: String?,
        val keyNotSaved: Boolean,
    )

    private class Phone(val addresses: List<String>, val charging: Boolean, val thermal: Thermal?)

    private class Server(val state: ServingState, val log: RequestLog, val key: String?)

    private val serverNow = combine(server.state, server.log, server.key, ::Server)
    private val choices = combine(chosen, slots, revealedIn, typedKey, keyNotSaved, ::Choices)
    private val phoneNow = combine(phone.addresses, phone.charging, phone.thermal, ::Phone)

    /** The page; null until its sources are read. */
    val page: StateFlow<ServerPage?> =
        combine(serverNow, chatModels, choices, phoneNow) { s, models, c, p -> pageOf(s, models, c, p) }
            .stateIn(viewModelScope, WhileOnScreen, null)

    /** The docked view; null until its sources are read. */
    val docked: StateFlow<Docked?> =
        combine(serverNow, phoneNow) { s, p -> dockedOf(s, p) }
            .stateIn(viewModelScope, WhileOnScreen, null)

    /** The pairing to approve or deny, over the Server page and the docked view; null when none asks. */
    val approval: StateFlow<Approval?> =
        server.pairing
            .map { request -> request?.let(::approvalOf) }
            .stateIn(viewModelScope, WhileOnScreen, null)

    fun choose(model: HfModel) {
        chosen.value = model
    }

    fun setSlots(count: Int) {
        slots.value = count
    }

    fun reveal(shown: Boolean) {
        revealedIn.value = currentSession().takeIf { shown }
    }

    // the session a choice is made in, compared by identity: a session that starts again is another
    private fun currentSession(): ServingState.Serving? = server.state.value as? ServingState.Serving

    /** The key's field changed. */
    fun typeKey(text: String) {
        typedKey.value = text
        keyNotSaved.value = false
    }

    /**
     * Keeps the key typed, then serves the model chosen (the default one until the person picks) with the slots
     * chosen. A key the settings refuse starts nothing, and says so under its field, which keeps it.
     */
    fun start() {
        background.launch {
            val model = chosen.value ?: preferred(chatModels.first()) ?: return@launch
            val typed = typedKey.value?.trim()
            if (!typed.isNullOrEmpty() && typed != server.key.first()) {
                try {
                    server.setKey(typed)
                } catch (e: IOException) {
                    // its type only, as the message could hold a path
                    Log.w("Server", "key not kept: ${e.javaClass.simpleName}")
                    keyNotSaved.value = true
                    return@launch
                }
            }
            if (server.key.first() == null) return@launch
            typedKey.value = null
            server.start(model, slots.value)
        }
    }

    /** Failed's Try again: the same start once more. */
    fun retry() = start()

    fun stop() {
        background.launch { server.stop() }
    }

    fun approvePairing(request: PairingRequest) = server.answerPairing(request, approved = true)

    fun denyPairing(request: PairingRequest) = server.answerPairing(request, approved = false)

    private fun pageOf(s: Server, models: List<LibraryModel>, c: Choices, p: Phone): ServerPage =
        when (val state = s.state) {
            is ServingState.Off -> {
                ServerPage.Off(
                    models.map(::choiceOf),
                    c.chosen?.takeIf { key -> models.any { it.key == key } } ?: preferred(models),
                    c.slots,
                    key = c.typedKey ?: s.key.orEmpty(),
                    keyNotSaved = c.keyNotSaved,
                )
            }

            is ServingState.Starting -> {
                ServerPage.Starting(Names.of(state.model), state.progress)
            }

            is ServingState.Serving -> {
                serving(state, s, c, p)
            }

            is ServingState.Failed -> {
                ServerPage.Failed(state.cause)
            }
        }

    private fun dockedOf(s: Server, p: Phone): Docked {
        val state = s.state as? ServingState.Serving ?: return Docked.Ended
        return Docked.Showing(
            asked = s.log.asked,
            speed = s.log.tokensPerSecond?.let { ServerFormat.number(it, locale) },
            busy = ServerFormat.slots(s.log.busy, state.slots),
            heat = p.thermal?.let(ServerFormat::heat),
            last =
                s.log.lines
                    .firstOrNull()
                    ?.let { ServerFormat.lastRequest(it, zone, locale) },
            url = p.addresses.firstOrNull()?.let { ServerFormat.url(it, state.port) },
        )
    }

    private fun serving(state: ServingState.Serving, s: Server, c: Choices, p: Phone): ServerPage.Serving {
        val revealed = c.revealedIn != null && c.revealedIn === state
        // a made key in four groups, which its matching takes with or without the dashes; the person's own as typed
        val key = s.key?.let(ServerKey::shown).orEmpty()
        val shownKey = if (revealed) key else ServerFormat.masked(key)
        val urls = p.addresses.map { ServerFormat.url(it, state.port) }
        val first = urls.firstOrNull()
        val id = state.model.toString()
        val snippets =
            first
                ?.let { url ->
                    ConnectSnippets.of(url, shownKey, id).zip(ConnectSnippets.of(url, key, id)) { shown, copy ->
                        SnippetView(shown.tool, shown.code, copy.code)
                    }
                }.orEmpty()
        return ServerPage.Serving(
            name = Names.of(state.model),
            urls = urls,
            key = KeyView(shownKey, key, revealed),
            slots = state.slots,
            busy = s.log.busy,
            asked = s.log.asked,
            speed = s.log.tokensPerSecond?.let { ServerFormat.speed(it, locale) },
            heat = p.thermal?.let(ServerFormat::heat),
            charging = p.charging,
            log =
                s.log.lines
                    .take(LOG_ROWS)
                    .map { ServerFormat.logRow(it, zone, locale) },
            snippets = snippets,
        )
    }

    private fun approvalOf(request: PairingRequest) =
        Approval(
            request.code,
            listOfNotNull(request.client, ServerFormat.device(request.userAgent)).joinToString(DOT),
            request,
        )

    private fun choiceOf(model: LibraryModel) =
        ServeChoice(
            model.key,
            model.name,
            Format.dottedText(model.key.tag?.asUiText(), Format.sizeText(model.totalBytes)),
        )

    /** The model for new chats, else the first on the phone. */
    private fun preferred(models: List<LibraryModel>): HfModel? =
        (
            models.firstOrNull { it.isDefault }
                ?: models.firstOrNull()
        )?.key

    private companion object {
        /** The log's newest rows the page lists; the server keeps more. */
        const val LOG_ROWS = 20
    }
}
