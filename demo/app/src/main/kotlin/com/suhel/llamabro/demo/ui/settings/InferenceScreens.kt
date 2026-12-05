package com.suhel.llamabro.demo.ui.settings

import androidx.annotation.StringRes
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.suhel.llamabro.demo.R
import com.suhel.llamabro.demo.chat.KnobSource
import com.suhel.llamabro.demo.chat.SamplingLayers
import com.suhel.llamabro.demo.data.ContextChoice
import com.suhel.llamabro.demo.data.ReplyLength
import com.suhel.llamabro.demo.data.settings.Knob
import com.suhel.llamabro.demo.designsystem.components.Choice
import com.suhel.llamabro.demo.designsystem.components.ChoiceList
import com.suhel.llamabro.demo.designsystem.components.GroupedList
import com.suhel.llamabro.demo.designsystem.components.LinkUnder
import com.suhel.llamabro.demo.designsystem.components.ListRow
import com.suhel.llamabro.demo.designsystem.components.Notice
import com.suhel.llamabro.demo.designsystem.components.SectionNote
import com.suhel.llamabro.demo.designsystem.components.SegmentedButton
import com.suhel.llamabro.demo.designsystem.components.TextAction
import com.suhel.llamabro.demo.designsystem.layout.Section
import com.suhel.llamabro.demo.models.LibraryModel
import com.suhel.llamabro.demo.runtime.kTokens
import com.suhel.llamabro.demo.text.UiText
import com.suhel.llamabro.demo.text.asUiText
import com.suhel.llamabro.demo.text.resolve
import com.suhel.llamabro.demo.text.uiPlural
import com.suhel.llamabro.demo.text.uiText
import com.suhel.llamabro.demo.ui.models.NO_CHAT_MODELS
import com.suhel.llamabro.hub.HfModel

/** A model in Settings › Inference: its name and how many of its values differ from its card's. */
data class SamplingModelRow(val key: HfModel, val name: String, val changed: Int)

/** Rows for the library's models, in the library's order. */
fun samplingRows(library: List<LibraryModel>, changed: Map<String, Int>): List<SamplingModelRow> =
    library.map { SamplingModelRow(it.key, it.name, changed[it.key.toString()] ?: 0) }

@Composable
fun InferenceScreen(
    viewModel: SettingsViewModel,
    onBack: () -> Unit,
    onGetModels: () -> Unit,
    onOpen: (HfModel) -> Unit,
) {
    val rows by viewModel.samplingRows.collectAsStateWithLifecycle()
    val settings by viewModel.state.collectAsStateWithLifecycle()
    val contextLine by viewModel.contextLine.collectAsStateWithLifecycle()
    InferenceContent(
        InferenceState(settings.context, contextLine, settings.replyLength, rows),
        viewModel::setContext,
        viewModel::setReplyLength,
        onOpen,
        onBack,
        onGetModels,
    )
}

/**
 * What Settings › Inference shows: the context length chosen and the line under it ([contextLine]: when a model
 * loaded at another length reloads, null when nothing changes), the reply length, and each model on the phone.
 */
data class InferenceState(
    val context: ContextChoice,
    val contextLine: UiText?,
    val length: ReplyLength,
    val rows: List<SamplingModelRow>,
)

/**
 * Settings › Inference (D157, amending D60 and D59): what the model reads and writes. The context length (D78), the
 * reply length, both for every model and chat, then each model on the phone, opening its values (D60). A model's
 * values start from its model card's recommendations; a chat can change them again for itself.
 */
@Composable
fun InferenceContent(
    state: InferenceState,
    onContext: (ContextChoice) -> Unit,
    onLength: (ReplyLength) -> Unit,
    onOpen: (HfModel) -> Unit,
    onBack: () -> Unit,
    onGetModels: () -> Unit,
) {
    SettingsPage(stringResource(R.string.settings_inference), onBack, Modifier.testTag("inference_settings")) {
        Section(stringResource(R.string.settings_context_length)) { ContextLength(state, onContext) }
        Section(stringResource(R.string.settings_reply_length)) { ReplyLengthList(state.length, onLength) }
        Section(stringResource(R.string.settings_models_on_this_phone)) {
            // an empty section is one grey line with its way forward, never a card (rule 20)
            if (state.rows.isEmpty()) {
                Notice(
                    NO_CHAT_MODELS.resolve(), // the Models and Server pages' words for the same state
                    Modifier.testTag("inference_no_models"),
                    TextAction(stringResource(R.string.common_get_a_model), onGetModels),
                )
            } else {
                GroupedList {
                    for (r in state.rows) {
                        row(key = r.key) {
                            ListRow(
                                r.name,
                                subtitle = changedLine(r.changed).resolve(),
                                chevron = true,
                                onClick = { onOpen(r.key) },
                            )
                        }
                    }
                }
            }
        }
    }
}

/**
 * How much of the chat the model sees at once: Automatic, or a ceiling the SDK still fits to memory (down to 4k, so a
 * load never fails for it), then when a model loaded at another length reloads. A change reloads the model, as a chip
 * change does (D72).
 */
@Composable
private fun ContextLength(state: InferenceState, onContext: (ContextChoice) -> Unit) {
    ChoiceList(
        ContextChoice.entries.map { Choice(it, it.title.resolve(), stringResource(it.subtitle)) },
        selected = state.context,
        onSelect = onContext,
        modifier = Modifier.testTag("context_length"),
    )
    state.contextLine?.let { SectionNote(it.resolve(), Modifier.testTag("context_line")) }
    SectionNote(stringResource(R.string.settings_context_note))
    SectionNote(stringResource(R.string.settings_reload_note))
}

/**
 * The reply's length limit, thinking and answer together: Automatic follows the Think level (D60); a reply that reaches
 * the limit stops, and Continue goes on.
 */
@Composable
private fun ReplyLengthList(chosen: ReplyLength, onLength: (ReplyLength) -> Unit) {
    ChoiceList(
        ReplyLength.entries.map { Choice(it, stringResource(it.title), stringResource(it.subtitle)) },
        selected = chosen,
        onSelect = onLength,
        modifier = Modifier.testTag("reply_length"),
    )
    SectionNote(stringResource(R.string.settings_length_note))
}

private val ContextChoice.title: UiText get() =
    tokens?.let { kTokens(it).asUiText() }
        ?: uiText(R.string.common_automatic)

@get:StringRes
private val ContextChoice.subtitle: Int
    get() =
        when (this) {
            ContextChoice.Automatic -> R.string.settings_context_automatic_about
            ContextChoice.UpTo4k -> R.string.settings_context_4k_about
            ContextChoice.UpTo8k -> R.string.settings_context_8k_about
            ContextChoice.UpTo16k -> R.string.settings_context_16k_about
            ContextChoice.UpTo32k -> R.string.settings_context_32k_about
        }

@get:StringRes
private val ReplyLength.title: Int
    get() =
        when (this) {
            ReplyLength.Automatic -> R.string.common_automatic
            ReplyLength.Short -> R.string.settings_reply_short
            ReplyLength.Long -> R.string.settings_reply_long
            ReplyLength.NoLimit -> R.string.settings_reply_no_limit
        }

// in words like the context length (Fit.WORDS_PER_TOKEN): 1,024 and 8,192 tokens
@get:StringRes
private val ReplyLength.subtitle: Int
    get() =
        when (this) {
            ReplyLength.Automatic -> R.string.settings_reply_automatic_about
            ReplyLength.Short -> R.string.settings_reply_short_about
            ReplyLength.Long -> R.string.settings_reply_long_about
            ReplyLength.NoLimit -> R.string.settings_reply_no_limit_about
        }

@Composable
fun InferenceModelScreen(viewModel: SettingsViewModel, key: HfModel, onBack: () -> Unit) {
    // samplingOf combines flows afresh on each call: remembered, so a recomposition keeps one subscription
    val sampling = remember(viewModel, key) { viewModel.samplingOf(key) }
    val layers by sampling.collectAsStateWithLifecycle(null)
    val name =
        viewModel.library
            .collectAsStateWithLifecycle()
            .value
            .firstOrNull { it.key == key }
            ?.name
            .orEmpty()
    layers?.let { l ->
        InferenceModelContent(
            name,
            l,
            onChange = { knob, value -> viewModel.setSampling(key, knob, value) },
            onReset = { viewModel.resetSampling(key) },
            onBack = onBack,
        )
    }
}

/**
 * One model's values: a row for each ([knobRows]), with Reset on those changed here, then whose values the rest are.
 * When the card recommends other values with thinking on, a switch says which set is shown; a change applies to both.
 */
@Composable
fun InferenceModelContent(
    name: String,
    layers: SamplingLayers,
    onChange: (Knob, Float?) -> Unit,
    onReset: () -> Unit,
    onBack: () -> Unit,
) {
    val card = layers.card
    var thinks by rememberSaveable { mutableStateOf(true) }
    val twoModes = card != null && card.thinking != card.answering
    SettingsPage(name, onBack, Modifier.testTag("inference_model")) {
        if (twoModes) {
            Section(stringResource(R.string.settings_showing_values_for)) {
                SegmentedButton(
                    listOf(stringResource(R.string.settings_thinking), stringResource(R.string.settings_not_thinking)),
                    if (thinks) 0 else 1,
                    { thinks = it == 0 },
                )
            }
        }
        val values = layers.resolve(thinks)
        val resources = LocalResources.current
        Section(stringResource(R.string.settings_values)) {
            GroupedList {
                knobRows(values, KnobSource.Model, { source -> modelNote(source)?.let(resources::getString) }, onChange)
            }
            unchangedNote(values.values.map { it.source }.toSet())?.let { SectionNote(it.resolve()) }
        }
        if (!layers.model.isEmpty) {
            LinkUnder(TextAction(stringResource(R.string.common_reset_to_model_defaults), onReset))
        }
    }
}

private fun changedLine(changed: Int): UiText =
    if (changed == 0) uiText(R.string.settings_model_defaults) else uiPlural(R.plurals.settings_values_changed, changed)
