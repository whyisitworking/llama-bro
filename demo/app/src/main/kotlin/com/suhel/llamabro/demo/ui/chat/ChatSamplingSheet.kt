package com.suhel.llamabro.demo.ui.chat

import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.runtime.Composable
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
    OptionsSheet(SAMPLING_TITLE, onDismiss, samplingReset(layers, onReset)) {
        samplingValues(layers, thinks, onChange)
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
) = OptionsBody(SAMPLING_TITLE, samplingReset(layers, onReset)) { samplingValues(layers, thinks, onChange) }

private fun samplingReset(layers: SamplingLayers, onReset: () -> Unit) =
    TextAction("Reset to the model's defaults", onReset).takeIf { !layers.chat.isEmpty }

private fun OptionSections.samplingValues(layers: SamplingLayers, thinks: Boolean, onChange: (Knob, Float?) -> Unit) {
    val values = layers.resolve(thinks)
    val note = unchangedNote(values.values.map { it.source }.toSet())
    list(note = note, tag = "chat_sampling") { knobRows(values, KnobSource.Chat, ::chatNote, onChange) }
}

private const val SAMPLING_TITLE = "Inference for this chat"

/** In a chat: only a value changed for it, or set for the model in Settings, says so. */
fun chatNote(source: KnobSource): String? =
    when (source) {
        KnobSource.Chat -> "Changed for this chat"
        KnobSource.Model -> "The model's setting"
        KnobSource.Card, KnobSource.Server -> null
    }
