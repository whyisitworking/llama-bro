package com.suhel.llamabro.demo.ui.chat

import android.content.res.Resources
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import com.suhel.llamabro.demo.R
import com.suhel.llamabro.demo.chat.KnobSource
import com.suhel.llamabro.demo.chat.SamplingLayers
import com.suhel.llamabro.demo.data.settings.Knob
import com.suhel.llamabro.demo.designsystem.components.TextAction
import com.suhel.llamabro.demo.designsystem.patterns.sheets.OptionSections
import com.suhel.llamabro.demo.designsystem.patterns.sheets.OptionsBody
import com.suhel.llamabro.demo.designsystem.patterns.sheets.OptionsSheet
import com.suhel.llamabro.demo.ui.settings.knobRows
import com.suhel.llamabro.demo.ui.settings.unchangedNote

/** The chat's own sampling values (D60), over its model's: a sheet from the model switcher. */
@Composable
fun ChatSamplingSheet(
    layers: SamplingLayers,
    thinks: Boolean,
    onChange: (Knob, Float?) -> Unit,
    onReset: () -> Unit,
    onDismiss: () -> Unit,
) {
    val resources = LocalResources.current
    OptionsSheet(
        stringResource(R.string.chat_sampling_title),
        onDismiss,
        samplingReset(onReset),
        !layers.chat.isEmpty,
    ) {
        samplingValues(resources, layers, thinks, onChange)
    }
}

/**
 * The sheet's contents, without the window: a row for each value ([knobRows]), with Reset on those this chat
 * changed, then whose values the rest are; the values shown are those of the chat's Think level. The sheet's reset puts
 * them all back to the model's.
 */
@Composable
fun ColumnScope.ChatSamplingContent(
    layers: SamplingLayers,
    thinks: Boolean,
    onChange: (Knob, Float?) -> Unit,
    onReset: () -> Unit,
) {
    val resources = LocalResources.current
    OptionsBody(stringResource(R.string.chat_sampling_title), samplingReset(onReset), !layers.chat.isEmpty) {
        samplingValues(resources, layers, thinks, onChange)
    }
}

@Composable
private fun samplingReset(onReset: () -> Unit) =
    TextAction(stringResource(R.string.common_reset_to_model_defaults), onReset)

private fun OptionSections.samplingValues(
    resources: Resources,
    layers: SamplingLayers,
    thinks: Boolean,
    onChange: (Knob, Float?) -> Unit,
) {
    val values = layers.resolve(thinks)
    val note = unchangedNote(values.values.map { it.source }.toSet())?.resolve(resources)
    list(note = note, tag = "chat_sampling") {
        knobRows(values, KnobSource.Chat, { source -> chatNote(source)?.let(resources::getString) }, onChange)
    }
}

/** In a chat: only a value changed for it, or set for the model in Settings, says so. */
@StringRes
fun chatNote(source: KnobSource): Int? =
    when (source) {
        KnobSource.Chat -> R.string.chat_changed_for_this_chat
        KnobSource.Model -> R.string.chat_model_setting
        KnobSource.Card, KnobSource.Server -> null
    }
