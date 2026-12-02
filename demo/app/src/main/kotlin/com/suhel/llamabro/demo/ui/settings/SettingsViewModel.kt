package com.suhel.llamabro.demo.ui.settings

import android.util.Log
import androidx.annotation.VisibleForTesting
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.suhel.llamabro.DeviceKind
import com.suhel.llamabro.demo.chat.InMemory
import com.suhel.llamabro.demo.chat.ModelMemory
import com.suhel.llamabro.demo.chat.SamplingLayers
import com.suhel.llamabro.demo.chat.SamplingStore
import com.suhel.llamabro.demo.data.AppLayout
import com.suhel.llamabro.demo.data.AppSettings
import com.suhel.llamabro.demo.data.ChipChoice
import com.suhel.llamabro.demo.data.ContextChoice
import com.suhel.llamabro.demo.data.KeepLoaded
import com.suhel.llamabro.demo.data.ReplyLength
import com.suhel.llamabro.demo.data.SettingsRepository
import com.suhel.llamabro.demo.data.TokenStore
import com.suhel.llamabro.demo.data.loadConfig
import com.suhel.llamabro.demo.data.settings.Knob
import com.suhel.llamabro.demo.designsystem.foundation.GlassTheme
import com.suhel.llamabro.demo.designsystem.foundation.ThemeMode
import com.suhel.llamabro.demo.models.DeviceFacts
import com.suhel.llamabro.demo.models.LibraryModel
import com.suhel.llamabro.demo.models.ModelRepository
import com.suhel.llamabro.demo.models.forChat
import com.suhel.llamabro.demo.runtime.contextLine
import com.suhel.llamabro.demo.runtime.runsOnLine
import com.suhel.llamabro.demo.ui.theme
import com.suhel.llamabro.hub.HfModel
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.io.IOException
import java.security.GeneralSecurityException
import java.security.ProviderException
import java.util.Locale

/** What the settings screens read and change. The token's text never leaves [TokenStore]. */
class SettingsViewModel(
    private val settings: SettingsRepository,
    private val tokens: TokenStore,
    private val models: ModelRepository,
    private val memory: ModelMemory,
    private val sampling: SamplingStore,
    /** The phone's chips, for Settings › Processor's choice (D72); the SDK is asked once, by the container. */
    private val facts: suspend () -> DeviceFacts = { DeviceFacts.Fallback },
) : ViewModel() {
    val state: StateFlow<AppSettings> =
        settings.settings.stateIn(
            viewModelScope,
            SharingStarted.WhileSubscribed(STOP_TIMEOUT),
            AppSettings(),
        )

    /** The chat models on the phone ([forChat]: never the Library's embedder). */
    val library: StateFlow<List<LibraryModel>> =
        models.library.map { it.forChat() }.stateIn(
            viewModelScope,
            SharingStarted.WhileSubscribed(STOP_TIMEOUT),
            emptyList(),
        )

    /** The model in memory now, or null (Settings › Memory). */
    val inMemory: StateFlow<InMemory?> =
        memory.inMemory.stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT), null)

    /** A reply holds the model: Unload waits until it ends. */
    val replying: StateFlow<Boolean> get() = memory.replying

    private val kinds: Flow<Set<DeviceKind>> = flow { emit(facts().kinds) }

    /** The kinds of chip this phone has; every kind until the SDK answers, so nothing is marked missing too soon. */
    val chips: StateFlow<Set<DeviceKind>> =
        kinds.stateIn(
            viewModelScope,
            SharingStarted.WhileSubscribed(STOP_TIMEOUT),
            DeviceKind.entries.toSet(),
        )

    /**
     * The line under the chip choice (D72): that the chip chosen isn't on this phone and what runs instead, where the
     * model runs and why when it landed off the chip chosen, or when a model loaded for an earlier choice moves; null
     * when there is nothing to say.
     */
    val runsOn: StateFlow<String?> =
        combine(
            memory.ready,
            settings.settings,
            memory.replying,
            kinds.unreadFirst(),
        ) { ready, s, replying, kinds ->
            val chosen = s.chip.kind
            when {
                // any model says where it landed once loaded for this choice; Automatic is on every phone
                chosen == null || ready?.config?.policy == s.chip.policy -> runsOnLine(ready, s.chip, replying)

                // until the phone's chips are read, nothing says a model will move to this one
                kinds == null -> null

                chosen !in kinds -> missingChipLine(chosen)

                else -> runsOnLine(ready, s.chip, replying)
            }
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT), null)

    /** The line under the context length: when a model loaded at another length reloads at the one chosen. */
    val contextLine: StateFlow<String?> =
        combine(memory.ready, settings.settings, memory.replying) { ready, s, replying ->
            contextLine(ready, s.context, replying)
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT), null)

    /** Settings › Inference's models, each with how many of its values were changed (D60). */
    val samplingRows: StateFlow<List<SamplingModelRow>> =
        combine(models.library, sampling.changed) { lib, changed ->
            samplingRows(lib.forChat(), changed.mapValues { it.value.values.size })
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT), emptyList())

    /** [key]'s card and its own values. */
    fun samplingOf(key: HfModel): Flow<SamplingLayers> = sampling.model(key)

    /** Sets [key]'s own value of [knob]; null gives it back its default. */
    fun setSampling(key: HfModel, knob: Knob, value: Float?) {
        viewModelScope.launch { sampling.setModel(key, knob, value) }
    }

    fun resetSampling(key: HfModel) {
        viewModelScope.launch { sampling.resetModel(key) }
    }

    fun setKeepLoaded(keep: KeepLoaded) {
        viewModelScope.launch { settings.setKeepLoaded(keep) }
    }

    fun unload() {
        viewModelScope.launch { memory.unload() }
    }

    // the one wait for replies to end after a chip or context change: a newer choice of either replaces it
    private var loadChange: Job? = null

    /** Saves [chip] and frees a model loaded for another choice once no reply holds it (D72). */
    fun setChip(chip: ChipChoice) = changeLoad { settings.setChip(chip) }

    /** Saves [context] and, as for a chip (D72), frees a model loaded for another length once no reply holds it. */
    fun setContext(context: ContextChoice) = changeLoad { settings.setContext(context) }

    /**
     * Saves a choice, then waits to free a model loaded under another config. Only the wait is cancelled by a newer
     * choice: the save runs in its own job, so a chip changed just before a context change is never lost.
     */
    private fun changeLoad(save: suspend () -> Unit) {
        val saved = viewModelScope.launch { save() }
        loadChange?.cancel()
        loadChange =
            viewModelScope.launch {
                saved.join()
                memory.loadConfigChanged { settings.settings.first().loadConfig }
            }
    }

    /** Waits for the pending chip or context change, if any, to end (tests). */
    @VisibleForTesting
    internal suspend fun awaitLoadChange() {
        loadChange?.join()
    }

    fun setReplyLength(length: ReplyLength) {
        viewModelScope.launch { settings.setReplyLength(length) }
    }

    /**
     * Voice mode's voices (D100): those of the models that spoke on their last load, in the order first met; empty
     * until a model that talks has loaded.
     */
    val voices: StateFlow<List<String>> =
        settings.talkingModels
            .map { models -> models.values.flatten().distinct() }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT), emptyList())

    fun setVoice(voice: String) {
        viewModelScope.launch { settings.voice.setVoice(voice) }
    }

    fun setCaptionYou(caption: Boolean) {
        viewModelScope.launch { settings.voice.setCaptionYou(caption) }
    }

    /** The phone's language, offered for dictation (D140); read once, as the app's locale stands when it opens. */
    val phoneLanguage: PhoneLanguage =
        PhoneLanguage.of(
            java.util.Locale
                .getDefault()
                .language,
        )

    fun setDictationLanguage(language: String?) {
        viewModelScope.launch { settings.voice.setDictationLanguage(language) }
    }

    // a counter, not a value: every write asks the store again, so what is shown is what is stored
    private val tokenWrites = MutableStateFlow(0)

    private val tokenSaved: Flow<Boolean> = tokenWrites.map { tokens.read() != null }

    /** Whether a token is saved: asked of the store at the start and after every write. */
    val hasToken: StateFlow<Boolean> =
        tokenSaved.stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT), false)

    /** Settings › Default model; null until the settings and the library are read. */
    val defaultModel: StateFlow<DefaultModelState?> =
        combine(settings.settings.map { it.defaultModel }, models.library) { pinned, library ->
            DefaultModelState(pinned, library.forChat())
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT), null)

    /** The Settings page: what each row says is chosen, or what its page is about until that is read. */
    val home: StateFlow<SettingsHomeState> =
        combine(
            settings.settings.unreadFirst(),
            models.library.map { it.forChat() }.unreadFirst(),
            kinds.unreadFirst(),
            tokenSaved.unreadFirst(),
        ) { s, onPhone, chips, token -> SettingsHomeState.of(s, onPhone, chips, token) }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT), SettingsHomeState())

    /** This flow's values after a null, so one not read yet holds back no other. */
    private fun <T : Any> Flow<T>.unreadFirst(): Flow<T?> = onStart<T?> { emit(null) }

    fun setLayout(layout: AppLayout) {
        viewModelScope.launch { settings.setLayout(layout) }
    }

    fun setTheme(theme: ThemeMode) {
        viewModelScope.launch { settings.setTheme(theme.theme()) }
    }

    /** Saves [glass] as the app's (D152); null goes back to the default. */
    fun setGlass(glass: GlassTheme?) {
        viewModelScope.launch { settings.setGlass(glass?.let(SavedGlass::encode)) }
    }

    fun pinDefault(modelKey: String?) {
        viewModelScope.launch { settings.pinDefault(modelKey) }
    }

    fun saveInstructions(about: String, style: String) {
        viewModelScope.launch { settings.setInstructions(about, style) }
    }

    private val _tokenFailure = MutableStateFlow<TokenFailure?>(null)

    /** The last save or removal that failed, until the next one works or the person closes it. */
    val tokenFailure: StateFlow<TokenFailure?> = _tokenFailure

    /**
     * Saves a pasted token privately, and calls [onSaved] once it is stored, so the field is cleared then and keeps
     * what was typed when it can't be stored; blank input removes it.
     */
    fun saveToken(token: String, onSaved: () -> Unit = {}) {
        viewModelScope.launch {
            val trimmed = token.trim()
            val stored =
                try {
                    tokens.write(trimmed.ifEmpty { null })
                    true
                } catch (e: IOException) {
                    tokenFailed(e)
                } catch (e: GeneralSecurityException) {
                    tokenFailed(e)
                } catch (e: ProviderException) {
                    tokenFailed(e) // the Keystore's
                } catch (e: IllegalStateException) {
                    tokenFailed(e) // the file wasn't replaced or deleted
                }
            tokenWrites.update { it + 1 }
            if (!stored) {
                _tokenFailure.value = if (trimmed.isEmpty()) TokenFailure.Remove else TokenFailure.Save
                return@launch
            }
            _tokenFailure.value = null
            onSaved()
            if (trimmed.isNotEmpty()) models.tokenSaved()
        }
    }

    fun removeToken() = saveToken("")

    fun dismissTokenFailure() {
        _tokenFailure.value = null
    }

    // the type only: the message could hold a path, and the token is never logged
    private fun tokenFailed(e: Exception): Boolean {
        Log.w("Settings", "token not stored: ${e.javaClass.simpleName}")
        return false
    }

    private companion object {
        const val STOP_TIMEOUT = 5_000L
    }
}

/** What happened to the token when it couldn't be stored: its page says which. */
enum class TokenFailure { Save, Remove }
