package com.suhel.llamabro.demo.ui.chat

import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import com.suhel.llamabro.demo.chat.KnobSource
import com.suhel.llamabro.demo.chat.SamplingLayers
import com.suhel.llamabro.demo.data.settings.Knob
import com.suhel.llamabro.demo.designsystem.components.DemoSheet
import com.suhel.llamabro.demo.designsystem.components.GroupedList
import com.suhel.llamabro.demo.designsystem.components.QuietButton
import com.suhel.llamabro.demo.designsystem.components.QuietButtonAlign
import com.suhel.llamabro.demo.designsystem.components.SectionNote
import com.suhel.llamabro.demo.designsystem.components.SheetHeader
import com.suhel.llamabro.demo.designsystem.foundation.DemoSpacing
import com.suhel.llamabro.demo.designsystem.layout.Stack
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
    DemoSheet(onDismissRequest = onDismiss) { ChatSamplingContent(layers, thinks, onChange, onReset) }
}

/**
 * The sheet's contents, without the window: a row for each value ([knobRows]), with Reset on those this chat
 * changed, then whose values the rest are; the values shown are those of the chat's Think level. "Use the model's
 * values" resets them all.
 */
@Composable
fun ColumnScope.ChatSamplingContent(
    layers: SamplingLayers,
    thinks: Boolean,
    onChange: (Knob, Float?) -> Unit,
    onReset: () -> Unit,
) {
    val values = layers.resolve(thinks)
    SheetHeader("Inference for this chat")
    Stack(DemoSpacing.block, Modifier.testTag("chat_sampling")) {
        GroupedList { knobRows(values, KnobSource.Chat, ::chatNote, onChange) }
        unchangedNote(values.values.map { it.source }.toSet())?.let { SectionNote(it) }
    }
    if (!layers.chat.isEmpty) {
        QuietButton(
            "Use the model's values",
            onReset,
            // with its own padding, the words start where the note's do
            Modifier.padding(start = DemoSpacing.block),
            maxLines = 2,
            align = QuietButtonAlign.Start,
        )
    }
}

/** In a chat: only a value changed for it, or set for the model in Settings, says so. */
fun chatNote(source: KnobSource): String? =
    when (source) {
        KnobSource.Chat -> "Changed for this chat"
        KnobSource.Model -> "The model's setting"
        KnobSource.Card, KnobSource.Server -> null
    }
