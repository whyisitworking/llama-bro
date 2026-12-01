package com.suhel.llamabro.demo.ui.shell

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.suhel.llamabro.demo.data.AppLayout
import com.suhel.llamabro.demo.data.ChatRepository
import com.suhel.llamabro.demo.data.ChatSummary
import com.suhel.llamabro.demo.data.SettingsRepository
import com.suhel.llamabro.demo.designsystem.foundation.GlassTheme
import com.suhel.llamabro.demo.designsystem.foundation.ThemeMode
import com.suhel.llamabro.demo.models.DownloadStatus
import com.suhel.llamabro.demo.models.ModelLibrary
import com.suhel.llamabro.demo.models.forChat
import com.suhel.llamabro.demo.models.isLibraryEmbedder
import com.suhel.llamabro.demo.models.withoutEmbedder
import com.suhel.llamabro.demo.ui.mode
import com.suhel.llamabro.demo.ui.models.DownloadsGlance
import com.suhel.llamabro.demo.ui.models.downloadItems
import com.suhel.llamabro.demo.ui.settings.SavedGlass
import com.suhel.llamabro.hub.HfModel
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.time.ZoneId

/** What the drawer's Models row says beside its name. */
sealed interface ModelCount {
    val note: String

    data class OnPhone(val models: Int) : ModelCount {
        override val note get() = "$models on this phone"
    }

    /** Nothing on the phone yet, and [models] arriving now; a paused, stopped or waiting download isn't. */
    data class Downloading(val models: Int) : ModelCount {
        override val note get() = "$models downloading"
    }
}

/** What both layouts read: the layout setting, the chats (searchable), how many models are on the phone. */
@OptIn(ExperimentalCoroutinesApi::class)
class ShellViewModel(
    private val chatRepository: ChatRepository,
    settings: SettingsRepository,
    models: ModelLibrary,
    private val clock: () -> Long = System::currentTimeMillis,
    private val zone: ZoneId = ZoneId.systemDefault(),
    /** Keeps the drawer's search across process death. */
    savedState: SavedStateHandle,
    /**
     * Deletes a chat; null deletes it here. The app's runs on its own scope, so the delete outlives this view model,
     * and stops a reply streaming into it first (ChatEngine.delete, D87).
     */
    private val deleteChat: ((Long) -> Unit)? = null,
    /** Whether server mode is serving (or loading) a model, for the drawer's Server row. */
    serving: Flow<Boolean> = flowOf(false),
) : ViewModel() {
    val layout: StateFlow<AppLayout?> =
        settings.settings
            .map<_, AppLayout?> { it.layout }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT), null)

    val theme: StateFlow<ThemeMode> =
        settings.settings
            .map { it.theme.mode() }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT), ThemeMode.System)

    /**
     * The app's glass (D152): the saved one, or the default when none is; null until the settings are read, so the
     * first screen waits for it rather than drawing the default glass for a frame.
     */
    val glass: StateFlow<GlassTheme?> =
        settings.settings
            .map<_, GlassTheme?> { SavedGlass.decode(it.glass) }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT), null)

    /** Whether first run has been seen; null until the settings are read. The Models page's intro starts from it. */
    val seenFirstRun: StateFlow<Boolean?> =
        settings.settings
            .map<_, Boolean?> { it.seenFirstRun }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT), null)

    /**
     * Whether the app starts on first run, the Models page: nothing seen yet and no chat model on the phone
     * ([forChat]). That page lists a model that can't chat, so it can be removed there; the Library's embedder isn't
     * listed. Null until both are known; the shell reads it once, for the start destination.
     */
    val startsWithFirstRun: StateFlow<Boolean?> =
        combine(
            settings.settings.map { it.seenFirstRun },
            models.library.map { it.forChat().isEmpty() },
        ) { seen, noChatModel -> !seen && noChatModel }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT), null)

    // user input: the drawer's search, kept across process death
    private val query = savedState.getMutableStateFlow(QUERY_KEY, "")
    val searchText: StateFlow<String> = query

    val chats: StateFlow<List<ChatSummary>> =
        query
            .flatMapLatest { chatRepository.chats(it) }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT), emptyList())

    /** The chats in the drawer's groups. */
    val groups: StateFlow<List<ChatGroup>> =
        chats
            .map { ChatListFormat.group(it, clock(), zone) }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT), emptyList())

    /** Where each download the Models page lists stands. */
    private val downloads: Flow<List<Pair<HfModel, DownloadStatus>>> =
        models.downloading
            .map { keys -> keys.filterNot { isLibraryEmbedder(it.repo) } }
            .distinctUntilChanged()
            .flatMapLatest { keys ->
                if (keys.isEmpty()) {
                    flowOf(emptyList())
                } else {
                    combine(keys.map(models::state)) { states -> keys.zip(states) }
                }
            }

    /**
     * How many models are on the phone, as the Models page lists them, or while there are none how many are arriving;
     * null until both are read, so the drawer never says "0" first.
     */
    val modelCount: StateFlow<ModelCount?> =
        combine(models.library.map { it.withoutEmbedder() }, downloads) { library, downloads ->
            // one that has landed is on the phone a moment before the library lists it
            val landed = downloads.filter { (_, status) -> status == DownloadStatus.Complete }.map { it.first }
            val onPhone = (library.map { it.key } + landed).distinct().size
            val arriving = downloads.count { (_, status) -> status is DownloadStatus.Downloading }
            if (onPhone == 0 && arriving > 0) ModelCount.Downloading(arriving) else ModelCount.OnPhone(onPhone)
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT), null)

    /** The downloads at a glance, for the drawer's row; null until they are read. */
    val downloadsGlance: StateFlow<DownloadsGlance?> =
        models
            .downloadItems()
            .map(DownloadsGlance::of)
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT), null)

    val serving: StateFlow<Boolean> =
        serving.stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT), false)

    fun search(q: String) {
        query.value = q
    }

    fun rename(id: Long, title: String) {
        if (title.isBlank()) return
        viewModelScope.launch { chatRepository.rename(id, title) }
    }

    fun delete(id: Long) {
        val delete = deleteChat
        if (delete != null) delete(id) else viewModelScope.launch { chatRepository.delete(id) }
    }

    fun now(): Long = clock()

    fun zone(): ZoneId = zone

    private companion object {
        const val STOP_TIMEOUT = 5_000L
        const val QUERY_KEY = "query"
    }
}
