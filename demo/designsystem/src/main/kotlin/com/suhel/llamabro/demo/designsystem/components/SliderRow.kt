package com.suhel.llamabro.demo.designsystem.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.layout
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.zIndex
import com.suhel.llamabro.demo.designsystem.R
import com.suhel.llamabro.demo.designsystem.foundation.DemoSize
import com.suhel.llamabro.demo.designsystem.foundation.DemoSpacing
import com.suhel.llamabro.demo.designsystem.foundation.DemoType
import com.suhel.llamabro.demo.designsystem.foundation.LocalDemoColors
import com.suhel.llamabro.demo.designsystem.layout.isLargeText
import kotlinx.coroutines.delay

/**
 * How long a slider holds a value the caller was handed, for the caller to apply it (the settings write is async); a
 * new `value` ends the hold sooner. Well above a slow write, so the old value never shows in between.
 */
private const val APPLY_MILLIS = 3_000L

/** What typed text means to a [SliderRow]: a number it can be set to, or why it can't be. */
@Immutable
sealed interface TypedValue {
    data class Number(val value: Float) : TypedValue

    data class Refused(val reason: String) : TypedValue
}

/**
 * Typing a [SliderRow]'s value instead of dragging to it. [range] is what the empty field says ("0 to 2"), [read] what
 * text in it means, and [onValue] takes the number as typed, which need not be one of the slider's stops. Text that is
 * [TypedValue.Refused] changes nothing: the reason shows under the field, and only a number can be set.
 */
@Immutable
class ValueEntry(val range: String, val read: (String) -> TypedValue, val onValue: (Float) -> Unit)

/**
 * A value set with a slider (Material's slider in a list row), for a group of settings such as sampling: the [title]
 * and the value as [valueText] on one line, under them what it does ([detail]) and where the value comes from ([note]),
 * with Reset beside the note when there is an [onReset], then the slider over the row's width. With an [entry] the
 * value is a text action that opens a field to type it in, in the slider's place. The words keep close: the blank part
 * of the value's and Reset's 48 dp targets lies over the text beside them, so the targets stay whole, for touch and for
 * a screen reader. [steps] are the stops between the ends, as Material's slider counts them; the ticks are not drawn,
 * as there can be a hundred. [stop] is the value a place on the slider sets, for a caller whose stops are round
 * numbers, which the slider's own floats are not quite. A [value] past an end of [range] shows as it is, with the
 * thumb at that end. The row keeps the value under the finger while it moves and calls [onValueChange] once, when the
 * finger lifts or a key moves it, so a setting is written once per change, not once per frame.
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
    stop: (Float) -> Float = { it },
    detail: String? = null,
    note: String? = null,
    onReset: (() -> Unit)? = null,
    entry: ValueEntry? = null,
) {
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
    // the text being typed, null while the value isn't being typed
    var typed by rememberSaveable { mutableStateOf<String?>(null) }
    val shown = moving ?: released ?: value
    Column(
        modifier
            .fillMaxWidth()
            .padding(horizontal = DemoSpacing.item)
            // a value that can be typed is a target, which has room over its words
            .padding(vertical = if (entry == null) DemoSpacing.block else DemoSpacing.inline),
        verticalArrangement = Arrangement.spacedBy(DemoSpacing.inline),
    ) {
        val text = typed
        // the slider goes as the field opens, so a drag on it never ends: it is dropped
        val onType = {
            typed = if (typed == null) "" else null
            moving = null
        }
        TitleAndValue(title, valueText(shown), onType.takeIf { entry != null })
        if (detail != null) {
            val overReset = note != null && onReset != null && text == null
            Detail(detail, overValue = entry != null, overReset = overReset)
        }
        if (entry != null && text != null) {
            ValueField(
                title,
                entry,
                text,
                onText = { typed = it },
                onSet = {
                    entry.onValue(it)
                    released = it
                    typed = null
                },
                onCancel = { typed = null },
            )
        }
        if (note != null) SourceNote(title, note, onReset)
        if (text == null) {
            ValueSlider(
                title,
                shown,
                valueText,
                range,
                steps,
                onMove = { moving = stop(it) },
                onRelease = {
                    moving?.let {
                        onValueChange(it)
                        released = it
                    }
                    moving = null
                },
            )
        }
    }
}

/** The [title], and the [value] on its line: a text action that opens its field when there is an [onType]. */
@Composable
private fun TitleAndValue(title: String, value: String, onType: (() -> Unit)?) {
    val colors = LocalDemoColors.current
    Row(
        // over the detail tucked under it: a screen reader is told only the part of the value nothing covers (F193)
        Modifier.zIndex(1f),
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
        if (onType == null) {
            // it ends on the text edge, where a value that can be typed does (D218)
            Text(
                value,
                Modifier.padding(end = DemoSpacing.block),
                color = colors.ink,
                style = DemoType.title,
                maxLines = 1,
            )
        } else {
            // it stays a button while its field is open, so nothing in the row moves: a tap then closes the field
            ValueAction(title, value, onType)
        }
    }
}

/**
 * What the value does, drawn under the blank part of the value's target ([overValue]) and Reset's ([overReset]). Both
 * together are one line of it, so a one-line text is as close to them as a longer one.
 */
@Composable
private fun Detail(text: String, overValue: Boolean, overReset: Boolean) {
    Text(
        text,
        Modifier.tucked(
            top = if (overValue) DemoSpacing.block + DemoSpacing.inline else DemoSpacing.none,
            bottom = if (overReset) DemoSpacing.block else DemoSpacing.none,
        ),
        color = LocalDemoColors.current.muted,
        style = DemoType.bodyMedium,
    )
}

/**
 * Draws text [top] higher, and what follows it [bottom] higher, into the gap and under a neighbouring text action's own
 * padding ([DemoSpacing.block]), which is blank at any font size.
 */
private fun Modifier.tucked(top: Dp, bottom: Dp): Modifier =
    layout { measurable, constraints ->
        val text = measurable.measure(constraints)
        val over = top.roundToPx()
        layout(text.width, (text.height - over - bottom.roundToPx()).coerceAtLeast(0)) { text.place(0, -over) }
    }

@Composable
private fun ValueSlider(
    title: String,
    value: Float,
    valueText: (Float) -> String,
    range: ClosedFloatingPointRange<Float>,
    steps: Int,
    onMove: (Float) -> Unit,
    onRelease: () -> Unit,
) {
    val colors = LocalDemoColors.current
    Slider(
        value = value,
        onValueChange = onMove,
        onValueChangeFinished = onRelease,
        valueRange = range,
        steps = steps,
        modifier =
            Modifier
                .fillMaxWidth()
                .heightIn(min = DemoSize.target)
                .semantics {
                    contentDescription = title
                    stateDescription = valueText(value)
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

/** The value as a text action that opens its field: named with its [title], as several rows show the same number. */
@Composable
private fun ValueAction(title: String, value: String, onClick: () -> Unit) {
    val name = stringResource(R.string.ds_value_of, title, value)
    val action = stringResource(R.string.ds_type_value)
    QuietButton(
        value,
        onClick,
        Modifier.semantics {
            contentDescription = name
            onClick(action, null)
        },
        align = QuietButtonAlign.End,
    )
}

/** Where the value comes from, with Reset at its end when this place set it; the words wrap before Reset gives way. */
@Composable
private fun SourceNote(title: String, note: String, onReset: (() -> Unit)?) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(DemoSpacing.block),
    ) {
        Text(note, Modifier.weight(1f), color = LocalDemoColors.current.muted, style = DemoType.bodyMedium)
        if (onReset != null) {
            val name = stringResource(R.string.ds_reset_value_of, title)
            QuietButton(
                stringResource(R.string.ds_reset_value),
                onReset,
                Modifier.semantics { contentDescription = name },
                align = QuietButtonAlign.End,
            )
        }
    }
}

/**
 * The value's field, focused as it opens, with Cancel and Set; the keyboard's Done is Set. While [text] isn't a number
 * the value can have, the reason shows under the field and neither sets anything. At large font the buttons move under
 * the field, so it keeps its width.
 */
@Composable
private fun ColumnScope.ValueField(
    title: String,
    entry: ValueEntry,
    text: String,
    onText: (String) -> Unit,
    onSet: (Float) -> Unit,
    onCancel: () -> Unit,
) {
    val read = text.takeIf { it.isNotBlank() }?.let(entry.read)
    val set = (read as? TypedValue.Number)?.let { number -> { onSet(number.value) } }
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { focus.requestFocus() }
    val field: @Composable (Modifier) -> Unit = {
        NumberField(
            text,
            onText,
            label = entry.range,
            unit = null,
            modifier = it.focusRequester(focus),
            description = stringResource(R.string.ds_value_of, title, entry.range),
            onDone = { set?.invoke() },
        )
    }
    val buttons: @Composable () -> Unit = {
        QuietButton(stringResource(R.string.ds_cancel), onCancel)
        QuietButton(
            stringResource(R.string.ds_set_value),
            { set?.invoke() },
            enabled = set != null,
            align = QuietButtonAlign.End,
        )
    }
    if (isLargeText()) {
        field(Modifier.fillMaxWidth())
        Row(Modifier.align(Alignment.End)) { buttons() }
    } else {
        Row(verticalAlignment = Alignment.CenterVertically) {
            field(Modifier.weight(1f))
            buttons()
        }
    }
    if (read is TypedValue.Refused) {
        Text(
            read.reason,
            Modifier.semantics { liveRegion = LiveRegionMode.Polite },
            color = LocalDemoColors.current.danger,
            style = DemoType.bodyMedium,
        )
    }
}
