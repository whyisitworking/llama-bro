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
import com.suhel.llamabro.demo.designsystem.components.CloseAction
import com.suhel.llamabro.demo.designsystem.components.DemoCard
import com.suhel.llamabro.demo.designsystem.components.LinkUnder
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
 * an [action] link. With [onDismiss] the line can also be closed: a small ✕ at its end. Two links sit on their own row
 * under the line; at large font ([isLargeText]) any link is under the words and starts where they do.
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
        // at large text the words keep the width, and the links are under them where they start, the main one first
        if (isLargeText() && action != null) {
            Column {
                Row {
                    Text(
                        text,
                        Modifier.weight(1f).padding(top = DemoSpacing.block),
                        color = colors.ink,
                        style = DemoType.bodyMedium,
                    )
                    if (onDismiss != null) CloseAction(onDismiss)
                }
                LinkUnder(action, inset = false)
                if (secondAction != null) LinkUnder(secondAction, inset = false)
            }
        } else if (action != null && secondAction != null) {
            // two actions do not fit beside the line: they are on the end of their own row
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
                    QuietButton(
                        text = secondAction.label,
                        onClick = secondAction.onClick,
                        align = QuietButtonAlign.End,
                    )
                    Spacer(Modifier.width(DemoSpacing.block))
                    QuietButton(text = action.label, onClick = action.onClick, align = QuietButtonAlign.End)
                    if (onDismiss != null) CloseAction(onDismiss)
                }
            }
        } else {
            Row(Modifier.heightIn(min = DemoSize.target), verticalAlignment = Alignment.CenterVertically) {
                Text(text, Modifier.weight(1f), color = colors.ink, style = DemoType.bodyMedium)
                if (action != null) {
                    Spacer(Modifier.width(DemoSpacing.block))
                    QuietButton(text = action.label, onClick = action.onClick, align = QuietButtonAlign.End)
                }
                if (onDismiss != null) CloseAction(onDismiss)
            }
        }
    }
}

/**
 * A limit whose fix is under way: the [text], then the fix as a row of its own under it, in the same card. The one
 * use is a download the line started (rule 23's [com.suhel.llamabro.demo.designsystem.patterns.models.DownloadRow],
 * the same as on every other screen), so the line never sits unchanged while something it started happens.
 */
@Composable
fun LimitLine(text: String, modifier: Modifier = Modifier, below: @Composable () -> Unit) {
    // the row brings its own inset, as in a list's card; the words take the same one
    DemoCard(modifier = modifier.fillMaxWidth(), contentPadding = PaddingValues(top = DemoSpacing.block)) {
        Column {
            Text(
                text,
                Modifier.padding(horizontal = DemoSpacing.item),
                color = LocalDemoColors.current.ink,
                style = DemoType.bodyMedium,
            )
            below()
        }
    }
}
