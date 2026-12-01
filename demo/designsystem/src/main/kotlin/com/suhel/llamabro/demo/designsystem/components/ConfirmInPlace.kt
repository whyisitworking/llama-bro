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
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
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
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.platform.LocalViewConfiguration
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.text
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.Dp
import com.suhel.llamabro.demo.designsystem.R
import com.suhel.llamabro.demo.designsystem.effects.FadeThrough
import com.suhel.llamabro.demo.designsystem.foundation.DemoSpacing
import com.suhel.llamabro.demo.designsystem.foundation.DemoType
import com.suhel.llamabro.demo.designsystem.foundation.LocalDemoColors
import com.suhel.llamabro.demo.designsystem.layout.isLargeText
import kotlinx.coroutines.delay

/**
 * Q3: a row that asks in place (D185). While [asking], [content] fades through (D119) to the [question] (title ink),
 * the [detail] (bodyMedium muted: what goes with it), then Cancel (a text action) and [confirm] (the filled
 * [PrimaryButtonStyle.Danger] button, D216) at the end, stacked at large font, [DemoSpacing.compact] under the words.
 * The confirm ignores touch for a double tap's length after the question appears, because it can come under the finger
 * that asked; a screen reader's click and a key act at once. No dialog. The question is a polite
 * live region: that is what announces it to TalkBack. After a key, it also takes focus, and when the question goes
 * (Cancel) focus returns to [content], so a keyboard or switch user keeps their place. A touch moves no focus: there it
 * would only be taken from a field that has it, and its page may change with it (the Models search). Back is the
 * caller's (BackHandler is not a dependency of :designsystem). The question and what follows it start [questionInset]
 * in, the row's own inset unless the row's text starts further in (a row that leads with a glyph asks on its text's
 * line, [DemoSpacing.textStart]), and [DemoSpacing.compact] from the row's top and foot, where a row's first line
 * starts, so that line stays put as the row turns into its question.
 */
@Composable
internal fun ConfirmInPlace(
    asking: Boolean,
    question: String,
    confirm: TextAction,
    onCancel: () -> Unit,
    modifier: Modifier = Modifier,
    detail: String? = null,
    questionInset: Dp = DemoSpacing.item,
    /** Whether the answer removes or deletes something, and is filled in the danger ink. */
    danger: Boolean = true,
    content: @Composable () -> Unit,
) {
    val colors = LocalDemoColors.current
    val restore = remember { FocusRequester() }
    // set once the question has taken focus: the content that comes back then takes it in turn, and never before
    val asked = remember { Asked() }
    val inputMode = LocalInputModeManager.current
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
                if (inputMode.inputMode == InputMode.Keyboard) {
                    asked.value = true
                    runCatching { focus.requestFocus() }
                }
            }
            val doubleTap = LocalViewConfiguration.current.doubleTapTimeoutMillis
            var takesTouch by remember { mutableStateOf(false) }
            LaunchedEffect(Unit) {
                delay(doubleTap)
                takesTouch = true
            }
            val confirmTouch = Modifier.ignoreTouchUnless { takesTouch }
            Column(
                Modifier.padding(
                    start = questionInset,
                    end = DemoSpacing.item,
                    top = DemoSpacing.compact,
                    bottom = DemoSpacing.compact,
                ),
                verticalArrangement = Arrangement.spacedBy(DemoSpacing.compact),
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(DemoSpacing.inline)) {
                    Text(
                        question,
                        Modifier
                            .semantics { liveRegion = LiveRegionMode.Polite }
                            .focusRequester(focus)
                            .focusable()
                            .spokenPlainly(question),
                        color = colors.ink,
                        style = DemoType.title,
                    )
                    if (detail != null) Text(detail, color = colors.muted, style = DemoType.bodyMedium)
                }
                val cancel = stringResource(R.string.ds_cancel)
                val style = if (danger) PrimaryButtonStyle.Danger else PrimaryButtonStyle.Accent
                if (isLargeText()) {
                    // at large font the pair stacks, the confirm first, so neither label is broken across lines
                    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(DemoSpacing.block)) {
                        PrimaryButton(
                            confirm.label,
                            confirm.onClick,
                            confirmTouch.fillMaxWidth(),
                            style = style,
                        )
                        QuietButton(cancel, onCancel, Modifier.fillMaxWidth(), maxLines = Int.MAX_VALUE)
                    }
                } else {
                    Row(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(DemoSpacing.block, Alignment.End),
                    ) {
                        QuietButton(cancel, onCancel, maxLines = Int.MAX_VALUE)
                        PrimaryButton(confirm.label, confirm.onClick, confirmTouch, style = style)
                    }
                }
            }
        }
    }
}

/**
 * A question a row asks in its own place (docs/design/design-system.md, rule 18): the [title], the [detail] line, the
 * [confirm] answer, filled in the danger ink when it removes or deletes something ([danger]), and "Cancel".
 */
@Immutable
data class RowQuestion(
    val title: String,
    val confirm: TextAction,
    val onCancel: () -> Unit,
    val detail: String? = null,
    val danger: Boolean = true,
)

/**
 * [content], or the [question] in its place ([ConfirmInPlace]). The question starts on the row's text ([inset]), and
 * keeps its words while it fades out.
 */
@Composable
fun AskInPlace(
    question: RowQuestion?,
    modifier: Modifier = Modifier,
    inset: DividerInset = DividerInset.Edge,
    content: @Composable () -> Unit,
) {
    val last = remember { mutableStateOf(question) }
    SideEffect { if (question != null) last.value = question }
    val shown = question ?: last.value
    ConfirmInPlace(
        asking = question != null,
        question = shown?.title.orEmpty(),
        confirm = shown?.confirm ?: TextAction("") {},
        onCancel = shown?.onCancel ?: {},
        modifier = modifier,
        detail = shown?.detail,
        questionInset = inset.start,
        danger = shown?.danger ?: true,
        content = content,
    )
}

/** Takes touches away from what is under it while not [takes]. A semantics click, which is no touch, gets through. */
private fun Modifier.ignoreTouchUnless(takes: () -> Boolean): Modifier =
    pointerInput(Unit) {
        awaitPointerEventScope {
            while (true) {
                val event = awaitPointerEvent(PointerEventPass.Initial)
                if (!takes()) event.changes.forEach { it.consume() }
            }
        }
    }

/** A flag kept across recompositions and read only by effects and focus callbacks, never by composition. */
private class Asked {
    var value = false
}

/** [words] as they are read aloud and found: a no-break space, which only keeps words together on screen, is plain. */
internal fun Modifier.spokenPlainly(words: String): Modifier =
    if (NO_BREAK_SPACE in words) {
        clearAndSetSemantics { text = AnnotatedString(words.replace(NO_BREAK_SPACE, ' ')) }
    } else {
        this
    }

private const val NO_BREAK_SPACE = '\u00A0'
