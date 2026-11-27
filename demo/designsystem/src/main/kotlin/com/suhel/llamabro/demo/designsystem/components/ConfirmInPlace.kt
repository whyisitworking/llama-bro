package com.suhel.llamabro.demo.designsystem.components

import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import com.suhel.llamabro.demo.designsystem.R
import com.suhel.llamabro.demo.designsystem.effects.FadeThrough
import com.suhel.llamabro.demo.designsystem.foundation.DemoSpacing
import com.suhel.llamabro.demo.designsystem.foundation.DemoType
import com.suhel.llamabro.demo.designsystem.foundation.LocalDemoColors

/**
 * Q3: a row that asks in place (D185). While [asking], [content] fades through (D119) to the [question] (title ink),
 * the [detail] (bodyMedium muted: what goes with it), then Cancel ([QuietButtonStyle.Outlined]) and [confirm]
 * ([QuietButtonStyle.Danger]) at the end. No dialog. The question is a polite live region: that is what announces
 * it to TalkBack. It also takes focus, and when the question goes (Cancel) focus returns to [content], so a keyboard
 * or switch user keeps their place; focus movement is for them, the live region carries the announcement. Back is the
 * caller's (BackHandler is not a dependency of :designsystem).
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
    val restore = remember { FocusRequester() }
    // set once the question has taken focus: the content that comes back then takes it in turn, and never before
    val asked = remember { Asked() }
    FadeThrough(asking, modifier.fillMaxWidth()) { shown ->
        if (!shown) {
            // the content takes focus back only right after Cancel, and is a focus stop only while it holds it: at
            // rest it adds no stop of its own to a keyboard's or TalkBack's way through the content
            var restoring by remember { mutableStateOf(asked.value) }
            val held = remember { Asked() }
            LaunchedEffect(Unit) {
                if (asked.value) runCatching { restore.requestFocus() }
                asked.value = false
            }
            Box(
                Modifier
                    .focusRequester(restore)
                    .onFocusChanged {
                        if (it.hasFocus) {
                            held.value = true
                        } else if (held.value) {
                            restoring = false
                        }
                    }.focusProperties { canFocus = restoring }
                    .focusable(),
            ) { content() }
        } else {
            val focus = remember { FocusRequester() }
            LaunchedEffect(Unit) {
                asked.value = true
                runCatching { focus.requestFocus() }
            }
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
                    QuietButton(stringResource(R.string.ds_cancel), onCancel, style = QuietButtonStyle.Outlined)
                    QuietButton(confirm.label, confirm.onClick, style = QuietButtonStyle.Danger)
                }
            }
        }
    }
}

/** A flag kept across recompositions and read only by effects and focus callbacks, never by composition. */
private class Asked {
    var value = false
}
