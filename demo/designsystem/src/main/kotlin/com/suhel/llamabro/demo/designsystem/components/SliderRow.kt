package com.suhel.llamabro.demo.designsystem.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextOverflow
import com.suhel.llamabro.demo.designsystem.foundation.DemoSize
import com.suhel.llamabro.demo.designsystem.foundation.DemoSpacing
import com.suhel.llamabro.demo.designsystem.foundation.DemoType
import com.suhel.llamabro.demo.designsystem.foundation.LocalDemoColors
import com.suhel.llamabro.demo.designsystem.layout.vertical
import kotlinx.coroutines.delay

/**
 * How long a slider holds a value the caller was handed, for the caller to apply it (the settings write is async); a
 * new `value` ends the hold sooner. Well above a slow write, so the old value never shows in between.
 */
private const val APPLY_MILLIS = 3_000L

/**
 * A value set with a slider (Material's slider in a list row), for a group of settings such as sampling: the [title]
 * and the value as [valueText] on one line, a [note] under them (where the value comes from), then the slider over the
 * row's width. [steps] are the stops between the ends, as Material's slider counts them; the ticks are not drawn, as
 * there can be a hundred. The row keeps the value under the finger while it moves and calls [onValueChange] once, when
 * the finger lifts or a key moves it, so a setting is written once per change, not once per frame.
 */
@Composable
fun SliderRow(
    title: String,
    value: Float,
    valueText: (Float) -> String,
    range: ClosedFloatingPointRange<Float>,
    steps: Int,
    onValueChange: (Float) -> Unit,
    modifier: Modifier = Modifier,
    note: String? = null,
) {
    val colors = LocalDemoColors.current
    // under the finger, then held after it lifts, so the value the caller is applying doesn't flicker back to the old
    // one first; a value the caller never applied (it clamped, or ignored it) goes back to the one it has after a
    // while, and a new `value` ends the hold. `moving` is not keyed by `value`: a write landing mid-drag must not
    // drop the drag
    var moving by remember { mutableStateOf<Float?>(null) }
    var released by remember(value) { mutableStateOf<Float?>(null) }
    LaunchedEffect(released) {
        if (released != null) {
            delay(APPLY_MILLIS)
            released = null
        }
    }
    val shown = moving ?: released ?: value
    Column(
        modifier
            .fillMaxWidth()
            .padding(horizontal = DemoSpacing.item, vertical = DemoSpacing.block),
        verticalArrangement = Arrangement.spacedBy(DemoSpacing.inline),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(DemoSpacing.block),
        ) {
            // at large font a long name ("Presence penalty") wraps beside its value rather than lose its end
            Text(
                title,
                Modifier.weight(1f),
                color = colors.ink,
                style = DemoType.title,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Text(valueText(shown), color = colors.ink, style = DemoType.title, maxLines = 1)
        }
        if (note != null) Text(note, color = colors.muted, style = DemoType.bodyMedium, maxLines = 1)
        Slider(
            value = shown,
            onValueChange = { moving = it },
            onValueChangeFinished = {
                moving?.let {
                    onValueChange(it)
                    released = it
                }
                moving = null
            },
            valueRange = range,
            steps = steps,
            modifier =
                Modifier
                    .fillMaxWidth()
                    .heightIn(min = DemoSize.target)
                    .semantics {
                        contentDescription = title
                        stateDescription = valueText(shown)
                    },
            colors =
                SliderDefaults.colors(
                    thumbColor = colors.accent,
                    activeTrackColor = colors.accent,
                    inactiveTrackColor = colors.hairline,
                    activeTickColor = Color.Transparent,
                    inactiveTickColor = Color.Transparent,
                ),
        )
    }
}
