package com.suhel.llamabro.demo.designsystem.patterns.chat

import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.systemGestureExclusion
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import com.suhel.llamabro.demo.designsystem.R
import com.suhel.llamabro.demo.designsystem.components.DemoIcons
import com.suhel.llamabro.demo.designsystem.effects.glass.LocalBackdrop
import com.suhel.llamabro.demo.designsystem.effects.glass.LocalGlassContainer
import com.suhel.llamabro.demo.designsystem.effects.glass.glass
import com.suhel.llamabro.demo.designsystem.foundation.DemoMotion
import com.suhel.llamabro.demo.designsystem.foundation.DemoSize
import com.suhel.llamabro.demo.designsystem.foundation.DemoSpacing
import com.suhel.llamabro.demo.designsystem.foundation.DemoType
import com.suhel.llamabro.demo.designsystem.foundation.FadeMask
import com.suhel.llamabro.demo.designsystem.foundation.LocalDemoColors
import com.suhel.llamabro.demo.designsystem.foundation.LocalGlass
import com.suhel.llamabro.demo.designsystem.layout.isLargeText
import kotlinx.coroutines.delay
import kotlin.math.abs

/**
 * The mic's slot in the message bar (D192): the mic, dictation's ✓, or a recording's ↑; while the mic is held, nothing,
 * as [HeldMic] is drawn over it. [onDiscard] throws the recording away and says whether it did. The touch belongs to
 * the slot and not to what it shows, so a finger keeps its gesture while the bar changes around it.
 */
@Composable
internal fun MicSlot(state: ComposerState, voice: ComposerVoiceActions, mic: MicGesture, onDiscard: () -> Boolean) {
    val recording = state.recording
    val dictation = state.dictation
    val presses = remember { MutableInteractionSource() }
    Box(
        Modifier
            .size(DemoSize.target)
            // the slot lies within the back gesture's edge, where a slide to cancel would start one
            .systemGestureExclusion()
            .micTouch(state, voice, mic, onDiscard, presses),
        contentAlignment = Alignment.Center,
    ) {
        when {
            dictation != null -> {
                BarFilledButton(
                    DemoIcons.Check,
                    stringResource(R.string.ds_finish_dictation),
                    voice.onFinishDictation,
                    // nothing has been heard yet while it gets ready
                    enabled = dictation.listening && !dictation.preparing,
                )
            }

            recording == null -> {
                MicButton(voice, mic, presses)
            }

            !mic.isHeld -> {
                BarFilledButton(
                    DemoIcons.Send,
                    stringResource(R.string.ds_send_recording),
                    voice.onSend,
                    enabled = !recording.settling,
                )
            }
        }
    }
}

/** The slot's touches while it shows the mic: a tap dictates, a hold records (D192). */
@Composable
private fun Modifier.micTouch(
    state: ComposerState,
    voice: ComposerVoiceActions,
    mic: MicGesture,
    onDiscard: () -> Boolean,
    presses: MutableInteractionSource,
): Modifier {
    val haptics = LocalHapticFeedback.current
    val justDictated by rememberJustDictated(state.dictation != null)
    val showsMic by rememberUpdatedState(state.showsMic)
    val recording by rememberUpdatedState(state.recording)
    val actions by rememberUpdatedState(voice)
    val discard by rememberUpdatedState(onDiscard)
    return pointerInput(mic, presses, haptics) {
        detectMicGesture(
            mic,
            showsMic = { showsMic },
            ignores = { justDictated },
            canLock = { recording?.live != false },
            presses = presses,
            onHold = {
                actions.onHold().also { started ->
                    if (started) haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                }
            },
            onEffect = { effect ->
                // a recording that failed under the finger can't be kept or thrown away: its slide isn't felt
                val slid =
                    when (effect) {
                        MicEffect.Lock -> recording != null
                        MicEffect.Discard -> discard()
                        else -> false
                    }
                if (slid) haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                when (effect) {
                    MicEffect.Tap -> (actions.onDictate ?: actions.onMicHint)()

                    MicEffect.Release -> actions.onRecordRelease()

                    MicEffect.Interrupted -> actions.onRecordInterrupted()

                    // above, or the recording simply goes on
                    MicEffect.Discard, MicEffect.Lock -> Unit
                }
            },
        )
    }
}

/**
 * True while [dictating] and for a moment after. ✓ is in the mic's place, so the second tap of a double tap on it, or a
 * tap made as a pause ended the dictation, would start another.
 */
@Composable
private fun rememberJustDictated(dictating: Boolean): State<Boolean> =
    produceState(initialValue = dictating, dictating) {
        if (!dictating && value) delay(DemoMotion.SWAP_MILLIS.toLong())
        value = dictating
    }

/**
 * The mic at rest. Its slot takes the touches; the clickable here is what TalkBack, Switch Access and a keyboard use,
 * where recording has no finger to hold it and goes on until ✕ or ↑. The record action is both the long click (a key
 * held down, or a screen reader's) and a named action, which the menus of the other services list.
 */
@Composable
private fun MicButton(voice: ComposerVoiceActions, mic: MicGesture, presses: MutableInteractionSource) {
    val colors = LocalDemoColors.current
    val dictate = voice.onDictate
    val recordLabel = stringResource(R.string.ds_record)
    val label = if (dictate != null) stringResource(R.string.ds_dictate) else recordLabel
    val record: () -> Unit = {
        mic.forget()
        voice.onRecord()
    }
    Box(
        Modifier
            .minimumInteractiveComponentSize()
            .size(DemoSize.barCircle)
            .clip(CircleShape)
            .semantics {
                contentDescription = label
                if (dictate != null) {
                    customActions =
                        listOf(
                            CustomAccessibilityAction(recordLabel) {
                                record()
                                true
                            },
                        )
                }
            }.combinedClickable(
                interactionSource = presses,
                indication = LocalIndication.current,
                role = Role.Button,
                onLongClickLabel = recordLabel.takeIf { dictate != null },
                onLongClick = record.takeIf { dictate != null },
                onClick = dictate ?: record,
            ),
        contentAlignment = Alignment.Center,
    ) {
        BarCircle(colors.hairline) { BarGlyph(DemoIcons.Mic, colors.ink) }
    }
}

/**
 * The mic under the finger, filled with the accent, which follows the finger to the start or up to the lock (D192).
 * Once the recording has stopped by itself (not [live]) it is ↑, as lifting the finger sends it, and there is no lock.
 * It follows with animations off too: the finger moves it, as it does the drawer. The recording's line names it.
 */
@Composable
internal fun HeldMic(mic: MicGesture, live: Boolean, modifier: Modifier = Modifier) {
    val colors = LocalDemoColors.current
    Box(modifier.size(DemoSize.target), contentAlignment = Alignment.Center) {
        if (live) {
            MicLock(
                Modifier.offset(y = -LockRise).graphicsLayer { alpha = 1f - mic.cancelProgress },
            )
        }
        BarCircle(
            colors.accent,
            Modifier.graphicsLayer {
                translationX = mic.offset.x
                translationY = mic.offset.y
            },
        ) { BarGlyph(if (live) DemoIcons.Mic else DemoIcons.Send, colors.onAccent) }
    }
}

/** The way from the held mic up to its lock, level with the recording's line: gone as the mic comes over it. */
@Composable
internal fun LockArrow(mic: MicGesture, modifier: Modifier = Modifier) {
    Icon(
        DemoIcons.ChevronDown,
        contentDescription = null,
        tint = LocalDemoColors.current.muted,
        modifier =
            modifier
                .graphicsLayer { alpha = 1f - maxOf(mic.cancelProgress, mic.lockProgress) }
                .rotate(HALF_TURN)
                .size(DemoSize.iconSmall),
    )
}

/**
 * Where a slide up goes: a lock the mic's size that floats over the bar, so it is glass over a page, and a tonal fill
 * elsewhere (D188).
 */
@Composable
private fun MicLock(modifier: Modifier) {
    val colors = LocalDemoColors.current
    val label = stringResource(R.string.ds_slide_to_lock)
    val backdrop = LocalBackdrop.current
    // it lies outside the bar, whose own passes draw only the glass on the bar
    CompositionLocalProvider(LocalGlassContainer provides null) {
        Box(
            modifier
                .size(DemoSize.barCircle)
                .then(
                    if (backdrop != null) {
                        Modifier
                            .glass(backdrop, LocalGlass.current.panel, answersTouch = false)
                            .clip(CircleShape)
                    } else {
                        Modifier.background(colors.accentSoft, CircleShape)
                    },
                ).semantics { contentDescription = label },
            contentAlignment = Alignment.Center,
        ) { BarGlyph(DemoIcons.Lock, colors.ink) }
    }
}

/** The lock's centre over the mic's: its near edge is where the finger reaches it, [DemoSize.slideToLock] up. */
private val LockRise = DemoSize.slideToLock + DemoSize.barCircle / 2

/** The chevron points down; the way to the lock is up. */
private const val HALF_TURN = 180f

/**
 * In place of the row's start while the mic is held (D192): where to slide. It moves ahead of the finger, which never
 * comes over it, and has faded out where the slide cancels. A person who can't slide taps it with another finger
 * ([onDiscard]).
 */
@Composable
internal fun SlideToCancel(mic: MicGesture, onDiscard: () -> Unit, modifier: Modifier = Modifier) {
    val colors = LocalDemoColors.current
    Box(
        modifier
            .height(DemoSize.target)
            .clip(CircleShape)
            .clickable(
                role = Role.Button,
                onClickLabel = stringResource(R.string.ds_discard_recording),
                onClick = onDiscard,
            ).fadeAtStart { abs(mic.offset.x) },
        contentAlignment = Alignment.Center,
    ) {
        Row(
            Modifier.graphicsLayer {
                alpha = 1f - mic.cancelProgress
                translationX = mic.offset.x
            },
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(DemoSpacing.block),
        ) {
            // at large font the words need the arrow's room, and say as much without it
            if (!isLargeText()) {
                Icon(
                    DemoIcons.Back,
                    contentDescription = null,
                    tint = colors.muted,
                    modifier = Modifier.size(DemoSize.iconSmall),
                )
            }
            Text(
                stringResource(R.string.ds_slide_to_cancel),
                color = colors.muted,
                style = DemoType.label,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

/**
 * Fades out what has moved by [moved] pixels to the start, over as much of the start as it has moved and up to
 * [DemoSize.edgeFade], so that it leaves softly rather than losing letters at an edge. At rest nothing is faded.
 */
private fun Modifier.fadeAtStart(moved: () -> Float): Modifier =
    graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
        .drawWithContent {
            drawContent()
            val fade = minOf(moved(), DemoSize.edgeFade.toPx())
            if (fade > 0f) {
                val (edge, full) =
                    if (layoutDirection == LayoutDirection.Rtl) size.width to size.width - fade else 0f to fade
                val mask =
                    if (edge < full) {
                        Brush.horizontalGradient(listOf(Color.Transparent, FadeMask), edge, full)
                    } else {
                        Brush.horizontalGradient(listOf(FadeMask, Color.Transparent), full, edge)
                    }
                drawRect(mask, blendMode = BlendMode.DstIn)
            }
        }

/**
 * Announces a recording just thrown away ([MicGesture.discarded]) from between the row's start and end, since the line
 * that showed it is gone; nothing is drawn.
 */
@Composable
internal fun Discarded(mic: MicGesture, state: ComposerState, modifier: Modifier = Modifier) {
    val discarded = mic.discarded
    LaunchedEffect(mic, discarded) {
        if (discarded != null) {
            delay(DISCARDED_MILLIS)
            mic.forget()
        }
    }
    if (discarded != null && state.recording == null) {
        val label = stringResource(R.string.ds_recording_discarded)
        Spacer(
            modifier.height(DemoSize.target).semantics {
                contentDescription = label
                liveRegion = LiveRegionMode.Polite
            },
        )
    } else {
        Spacer(modifier)
    }
}

/**
 * The one-time line that a hold on the mic records a voice message (D192). It names the mic and has a line of its own,
 * since in the row it would be beside Think, or be cut, as often as beside the mic.
 */
@Composable
internal fun MicHint(modifier: Modifier = Modifier) {
    Text(
        stringResource(R.string.ds_mic_hint),
        color = LocalDemoColors.current.muted,
        style = DemoType.label,
        textAlign = TextAlign.End,
        modifier = modifier,
    )
}

/** How long a screen reader can find that a recording was thrown away: it looks for changes a few times a second. */
private const val DISCARDED_MILLIS = 2_000L
