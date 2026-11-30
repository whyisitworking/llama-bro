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
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.AnnotatedString
import com.suhel.llamabro.demo.designsystem.R
import com.suhel.llamabro.demo.designsystem.effects.edgeFade
import com.suhel.llamabro.demo.designsystem.foundation.DemoShapes
import com.suhel.llamabro.demo.designsystem.foundation.DemoSpacing
import com.suhel.llamabro.demo.designsystem.foundation.DemoType
import com.suhel.llamabro.demo.designsystem.foundation.LocalDemoColors
import com.suhel.llamabro.demo.designsystem.layout.isLargeText
import androidx.compose.ui.semantics.text as titleText

/**
 * A small question with two answers ("Remove Qwen3.5 0.8B? This frees 0.7 GB."): the surface card on the scrim, the
 * title, one plain line, a filled primary [confirmLabel] and, when it is [cancellable], a text "Cancel" beside it: the
 * answer that does something is the only filled shape (C1). A [danger] confirm (it deletes: "Cancel download",
 * "Remove") is filled in the danger ink ([PrimaryButtonStyle.Danger]), never the accent. [content], when given, sits
 * between the line and the buttons (the fit symbols' key in "What's a model?"). The window is Material's; the card is
 * [DialogCard].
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
    cancellable: Boolean = false,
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
            cancellable = cancellable,
            danger = danger,
            content = content,
        )
    }
}

/**
 * The dialog's card on its own, for previews, the gallery and the sample
 * snapshots (D178), where a window can't be drawn. The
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
    cancellable: Boolean = false,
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
        verticalArrangement = Arrangement.spacedBy(DemoSpacing.block),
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
            verticalArrangement = Arrangement.spacedBy(DemoSpacing.block),
        ) {
            Text(text, color = colors.muted, style = DemoType.bodyMedium)
            content?.invoke()
        }
        DialogButtons(confirmLabel, onConfirm, cancellable, onDismiss, danger)
    }
}

/** The dialog's two buttons, one height: side by side at the end, or stacked full width at large font. */
@Composable
private fun DialogButtons(
    confirmLabel: String,
    onConfirm: () -> Unit,
    cancellable: Boolean,
    onDismiss: () -> Unit,
    danger: Boolean,
) {
    val confirm: @Composable (Modifier) -> Unit = { m ->
        PrimaryButton(
            confirmLabel,
            onConfirm,
            m,
            style = if (danger) PrimaryButtonStyle.Danger else PrimaryButtonStyle.Accent,
        )
    }
    val dismiss: @Composable (Modifier) -> Unit = { m ->
        if (cancellable) QuietButton(stringResource(R.string.ds_cancel), onDismiss, m, maxLines = Int.MAX_VALUE)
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
