package com.suhel.llamabro.demo.designsystem.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.BasicAlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.AnnotatedString
import com.suhel.llamabro.demo.designsystem.effects.edgeFade
import com.suhel.llamabro.demo.designsystem.foundation.DemoShapes
import com.suhel.llamabro.demo.designsystem.foundation.DemoSpacing
import com.suhel.llamabro.demo.designsystem.foundation.DemoType
import com.suhel.llamabro.demo.designsystem.foundation.LocalDemoColors
import com.suhel.llamabro.demo.designsystem.layout.Gap
import com.suhel.llamabro.demo.designsystem.layout.isLargeText
import androidx.compose.ui.semantics.text as titleText

/**
 * A small question with two answers ("Remove Qwen3.5 0.8B? This frees 0.7 GB."): the surface card on the scrim, the
 * title, one plain line, a primary [confirmLabel] and, when there is a [dismissLabel], a bordered quiet one beside it
 * ("Keep"), never underlined text. A [danger] confirm (it deletes: "Cancel download", "Remove") is drawn in the danger
 * ink, bordered, never the accent. [content], when given, sits between the line and the buttons
 * (the fit symbols' key in "What's a model?"). The window is Material's; the card is [DialogCard].
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DemoDialog(
    title: String,
    text: String,
    confirmLabel: String,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    dismissLabel: String? = null,
    danger: Boolean = false,
    content: (@Composable () -> Unit)? = null,
) {
    BasicAlertDialog(onDismissRequest = onDismiss, modifier = modifier) {
        DialogCard(
            title,
            text,
            confirmLabel,
            onConfirm,
            onDismiss,
            dismissLabel = dismissLabel,
            danger = danger,
            content = content,
        )
    }
}

/**
 * The dialog's card on its own, for previews, screenshot tests and the gallery, where a window can't be drawn. The
 * title is a step over the line (title over bodyMedium, at any font size); the line and [content] scroll between the
 * title and the buttons, fading at their foot while there is more, so the buttons stay on screen at large font. At
 * large font ([isLargeText]) the buttons stack full width, the confirm on top, and a label wraps rather than being
 * cut ("Cancel do…").
 */
@Composable
fun DialogCard(
    title: String,
    text: String,
    confirmLabel: String,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    dismissLabel: String? = null,
    danger: Boolean = false,
    content: (@Composable () -> Unit)? = null,
) {
    val colors = LocalDemoColors.current
    val scroll = rememberScrollState()
    Column(
        modifier
            .fillMaxWidth()
            .clip(DemoShapes.card)
            .background(colors.surface)
            .padding(DemoSpacing.section),
        verticalArrangement = Arrangement.spacedBy(Gap.Block.size),
    ) {
        // a real step over the line at every font scale: at 2x the non-linear scaling left a 16 sp title barely
        // over a 14 sp line ("What's a model?"), so the title is the screen title's size
        // a no-break space keeps a name with its size on screen; read aloud and found, the
        // title has a plain space
        val spoken =
            if (NO_BREAK_SPACE in title) {
                Modifier.clearAndSetSemantics { titleText = AnnotatedString(title.replace(NO_BREAK_SPACE, ' ')) }
            } else {
                Modifier
            }
        Box(spoken) { Text(title, color = colors.ink, style = DemoType.screenTitle) }
        Column(
            Modifier
                .weight(1f, fill = false)
                .edgeFade({ scroll.canScrollForward })
                .verticalScroll(scroll)
                .testTag(DsTags.DIALOG_SCROLL),
            verticalArrangement = Arrangement.spacedBy(Gap.Block.size),
        ) {
            Text(text, color = colors.muted, style = DemoType.bodyMedium)
            content?.invoke()
        }
        DialogButtons(confirmLabel, onConfirm, dismissLabel, onDismiss, danger)
    }
}

/** The dialog's two buttons, one height: side by side at the end, or stacked full width at large font. */
@Composable
private fun DialogButtons(
    confirmLabel: String,
    onConfirm: () -> Unit,
    dismissLabel: String?,
    onDismiss: () -> Unit,
    danger: Boolean,
) {
    val confirm: @Composable (Modifier) -> Unit = { m ->
        if (danger) {
            QuietButton(confirmLabel, onConfirm, m, bordered = true, destructive = true, maxLines = Int.MAX_VALUE)
        } else {
            PrimaryButton(confirmLabel, onConfirm, m)
        }
    }
    val dismiss: @Composable (Modifier) -> Unit = { m ->
        if (dismissLabel != null) QuietButton(dismissLabel, onDismiss, m, bordered = true, maxLines = Int.MAX_VALUE)
    }
    if (isLargeText()) {
        Column(
            Modifier.fillMaxWidth().padding(top = DemoSpacing.compact),
            verticalArrangement = Arrangement.spacedBy(DemoSpacing.block),
        ) {
            confirm(Modifier.fillMaxWidth())
            dismiss(Modifier.fillMaxWidth())
        }
    } else {
        Row(
            Modifier.fillMaxWidth().padding(top = DemoSpacing.compact),
            horizontalArrangement = Arrangement.spacedBy(DemoSpacing.block, Alignment.End),
        ) {
            dismiss(Modifier)
            confirm(Modifier)
        }
    }
}

private const val NO_BREAK_SPACE = '\u00A0'
