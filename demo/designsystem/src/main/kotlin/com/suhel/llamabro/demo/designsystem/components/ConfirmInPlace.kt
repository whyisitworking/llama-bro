package com.suhel.llamabro.demo.designsystem.components

import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import com.suhel.llamabro.demo.designsystem.effects.FadeThrough
import com.suhel.llamabro.demo.designsystem.foundation.DemoSpacing
import com.suhel.llamabro.demo.designsystem.foundation.DemoType
import com.suhel.llamabro.demo.designsystem.foundation.LocalDemoColors

/**
 * Q3: a row that asks in place (D185). While [asking], [content] fades through (D119) to the [question] (title ink),
 * the [detail] (bodyMedium muted: what goes with it), then Cancel ([QuietButtonStyle.Outlined]) and [confirm]
 * ([QuietButtonStyle.Danger]) at the end. No dialog. The question is a polite live region and takes focus, so
 * TalkBack reads it. Back is the caller's (BackHandler is not a dependency of :designsystem).
 */
@Composable
fun ConfirmInPlace(
    asking: Boolean,
    question: String,
    confirm: TextAction,
    onCancel: () -> Unit,
    modifier: Modifier = Modifier,
    detail: String? = null,
    content: @Composable () -> Unit,
) {
    val colors = LocalDemoColors.current
    FadeThrough(asking, modifier.fillMaxWidth()) { shown ->
        if (!shown) {
            content()
        } else {
            val focus = remember { FocusRequester() }
            LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
            Column(
                Modifier.padding(horizontal = DemoSpacing.item, vertical = DemoSpacing.block),
                verticalArrangement = Arrangement.spacedBy(DemoSpacing.inline),
            ) {
                Text(
                    question,
                    Modifier
                        .semantics { liveRegion = LiveRegionMode.Polite }
                        .focusRequester(focus)
                        .focusable(),
                    color = colors.ink,
                    style = DemoType.title,
                )
                if (detail != null) Text(detail, color = colors.muted, style = DemoType.bodyMedium)
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(DemoSpacing.block, Alignment.End),
                ) {
                    QuietButton("Cancel", onCancel, style = QuietButtonStyle.Outlined)
                    QuietButton(confirm.label, confirm.onClick, style = QuietButtonStyle.Danger)
                }
            }
        }
    }
}
