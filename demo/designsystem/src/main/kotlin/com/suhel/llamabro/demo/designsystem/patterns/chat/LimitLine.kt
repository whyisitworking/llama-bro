package com.suhel.llamabro.demo.designsystem.patterns.chat

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import com.suhel.llamabro.demo.designsystem.R
import com.suhel.llamabro.demo.designsystem.components.DemoCard
import com.suhel.llamabro.demo.designsystem.components.DemoIcons
import com.suhel.llamabro.demo.designsystem.components.IconAction
import com.suhel.llamabro.demo.designsystem.components.IconActionStyle
import com.suhel.llamabro.demo.designsystem.components.QuietButton
import com.suhel.llamabro.demo.designsystem.components.QuietButtonAlign
import com.suhel.llamabro.demo.designsystem.components.TextAction
import com.suhel.llamabro.demo.designsystem.foundation.DemoSize
import com.suhel.llamabro.demo.designsystem.foundation.DemoSpacing
import com.suhel.llamabro.demo.designsystem.foundation.DemoType
import com.suhel.llamabro.demo.designsystem.foundation.LocalDemoColors
import com.suhel.llamabro.demo.designsystem.layout.isLargeText

/**
 * An honest limit, said once in one plain line with its fix (demo design §4.4): the [text] and, when there is one,
 * an [action] button. With [onDismiss] the line is a note the person can close: a small ✕ at its end. Two actions, or
 * one at large font ([isLargeText]), sit on their own row under the line.
 */
@Composable
fun LimitLine(
    text: String,
    action: TextAction?,
    modifier: Modifier = Modifier,
    secondAction: TextAction? = null,
    onDismiss: (() -> Unit)? = null,
) {
    val colors = LocalDemoColors.current
    DemoCard(
        modifier = modifier.fillMaxWidth(),
        contentPadding =
            PaddingValues(
                start = DemoSpacing.item,
                end = DemoSpacing.block,
                top = DemoSpacing.block,
                bottom = DemoSpacing.block,
            ),
    ) {
        // two actions do not fit beside the line, nor one at large font, where beside it the words get a column a few
        // letters wide: the line, then the actions on the end of their own row
        if (action != null && (secondAction != null || isLargeText())) {
            Column {
                Text(
                    text,
                    Modifier.padding(top = DemoSpacing.block, end = DemoSpacing.block),
                    color = colors.ink,
                    style = DemoType.bodyMedium,
                )
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (secondAction != null) {
                        QuietButton(
                            text = secondAction.label,
                            onClick = secondAction.onClick,
                            align = QuietButtonAlign.End,
                        )
                        Spacer(Modifier.width(DemoSpacing.block))
                    }
                    QuietButton(text = action.label, onClick = action.onClick, align = QuietButtonAlign.End)
                    if (onDismiss != null) DismissAction(onDismiss)
                }
            }
        } else {
            Row(Modifier.heightIn(min = DemoSize.target), verticalAlignment = Alignment.CenterVertically) {
                Text(text, Modifier.weight(1f), color = colors.ink, style = DemoType.bodyMedium)
                if (action != null) {
                    Spacer(Modifier.width(DemoSpacing.block))
                    QuietButton(text = action.label, onClick = action.onClick, align = QuietButtonAlign.End)
                }
                if (onDismiss != null) DismissAction(onDismiss)
            }
        }
    }
}

/** The small muted ✕ that closes a [LimitLine] note. */
@Composable
private fun DismissAction(onDismiss: () -> Unit) {
    IconAction(DemoIcons.Close, stringResource(R.string.ds_dismiss), onDismiss, style = IconActionStyle.Quiet)
}
