package com.suhel.llamabro.demo.chat

import com.suhel.llamabro.demo.data.SettingsRepository
import com.suhel.llamabro.demo.models.LibraryModel
import com.suhel.llamabro.demo.models.ModelRepository
import com.suhel.llamabro.demo.models.Names
import com.suhel.llamabro.demo.runtime.Limit
import com.suhel.llamabro.demo.runtime.ModelHost
import com.suhel.llamabro.hub.HfModel
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn

/**
 * What a chat shows of the model it has chosen: its name, what it can do, and how it stands (missing, arriving, waking,
 * ready); and whether a model can take a message. It only follows its sources, in [scope], the chat handle's; a turn
 * never reads what is shown.
 */
@OptIn(ExperimentalCoroutinesApi::class)
internal class ChosenModel(
    choice: StateFlow<ModelChoice>,
    private val library: StateFlow<List<LibraryModel>?>,
    private val host: ModelHost,
    models: ModelRepository,
    private val settings: SettingsRepository,
    scope: CoroutineScope,
) {
    // every flow here is eager in the chat handle's scope: they run as long as the chat is open, and the chat's
    // view model reads the model's state directly

    /** The model this chat uses (null until it is known), for the switcher's check mark. */
    val current: StateFlow<HfModel?> =
        choice
            .map { it.key }
            .distinctUntilChanged()
            .stateIn(scope, SharingStarted.Eagerly, null)

    /** The chosen model once it is on the phone, and each other one chosen that is. */
    val onPhone: Flow<HfModel> =
        combine(choice, library) { chosen, lib -> chosen.key?.takeIf { key -> lib?.any { it.key == key } == true } }
            .filterNotNull()
            .distinctUntilChanged()

    /**
     * The model's name for the header, whatever state it is in; empty until the model is looked up, then
     * [NO_MODEL_TITLE] for a new chat with no model chosen.
     */
    val name: StateFlow<String> =
        choice
            .map { chosen ->
                when (chosen) {
                    ModelChoice.Unknown -> ""
                    ModelChoice.None -> NO_MODEL_TITLE
                    is ModelChoice.Chosen -> Names.of(chosen.key)
                }
            }.stateIn(scope, SharingStarted.Eagerly, "")

    /** What the chat's model can do as the chat shows it ([sensesOf]); nothing while no model is chosen. */
    val senses: StateFlow<Senses> =
        combine(
            choice,
            host.state,
            settings.modelSenses,
            settings.talkingModels,
        ) { chosen, hostState, known, talk ->
            chosen.key?.let { sensesOf(it, hostState, known[it.toString()], talk.keys) } ?: NO_MODEL_SENSES
        }.stateIn(scope, SharingStarted.Eagerly, NO_MODEL_SENSES)

    val model: StateFlow<ChatModelState> =
        combine(
            choice,
            library,
            host.state,
            settings.modelSenses,
            settings.talkingModels,
        ) { chosen, lib, hostState, known, talking ->
            ModelInputs(chosen, lib, hostState, known, talking.keys)
        }.flatMapLatest { inputs ->
            val key = inputs.choice.key
            val lib = inputs.library
            val hostState = inputs.host
            when {
                // looked up and none chosen: nothing to load, so no wake line
                key == null -> {
                    if (inputs.choice == ModelChoice.None) flowOf(ChatModelState.NoModel) else emptyFlow()
                }

                lib == null -> {
                    emptyFlow()
                }

                else -> {
                    val name = Names.of(key)
                    if (lib.none { it.key == key }) {
                        models.state(key).map { missingOrDownloading(name, it) }
                    } else {
                        flowOf(readyOrWaking(key, name, hostState, inputs.senses, inputs.talking))
                    }
                }
            }
        }.stateIn(scope, SharingStarted.Eagerly, ChatModelState.Waking())

    /**
     * Why [key]'s model can't take a message with [pictures] or a [voice] message; null when it can. Its own answer
     * once it is loaded, else what its header or last load said, else the catalog ([sensesOf]).
     */
    suspend fun refusalBy(key: HfModel, pictures: Boolean, voice: Boolean): Limit? {
        val known = settings.modelSenses.first()
        val talking = settings.talkingModels.first().keys
        val senses = sensesOf(key, host.state.value, known[key.toString()], talking)
        // a model on the phone that sees, by what is known of each (D155), else the catalog
        val seer =
            library.value?.firstOrNull {
                sensesOf(it.key, host.state.value, known[it.key.toString()], emptySet()).sees
            }
        return refusal(senses.sees, senses.hears, pictures, voice, Names.of(key), seer?.name)
    }
}

/** A chat with no model chosen can do nothing yet. */
private val NO_MODEL_SENSES = Senses(thinks = false, sees = false, hears = false, talks = false)
