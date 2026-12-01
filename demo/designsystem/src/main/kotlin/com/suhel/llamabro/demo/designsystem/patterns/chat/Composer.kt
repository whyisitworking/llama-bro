package com.suhel.llamabro.demo.designsystem.patterns.chat

import androidx.compose.animation.Crossfade
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import com.suhel.llamabro.demo.designsystem.R
import com.suhel.llamabro.demo.designsystem.components.DemoIcons
import com.suhel.llamabro.demo.designsystem.effects.glass.LocalBackdrop
import com.suhel.llamabro.demo.designsystem.effects.glass.glass
import com.suhel.llamabro.demo.designsystem.effects.softShadow
import com.suhel.llamabro.demo.designsystem.foundation.DemoElevation
import com.suhel.llamabro.demo.designsystem.foundation.DemoMotion
import com.suhel.llamabro.demo.designsystem.foundation.DemoShapes
import com.suhel.llamabro.demo.designsystem.foundation.DemoSize
import com.suhel.llamabro.demo.designsystem.foundation.DemoSpacing
import com.suhel.llamabro.demo.designsystem.foundation.DemoType
import com.suhel.llamabro.demo.designsystem.foundation.LocalDemoColors
import com.suhel.llamabro.demo.designsystem.foundation.LocalGlass
import com.suhel.llamabro.demo.designsystem.foundation.animationsDisabled

/** How hard the model thinks before it answers (demo design §4.4). */
enum class ThinkLevel { Off, Quick, Balanced, Deep }

/**
 * What the message bar shows. [think] is null when the model can't think (no Think bulb); [canAttach] shows the
 * **+**; [busy] turns send into stop; [hasAttachment] (a photo is attached) lets send act without text. Send is
 * quiet and does nothing while there is nothing to send, the way the common chat bars do. [canRecord] (a model that
 * hears, D76) shows the mic while the text is empty: in send's place, or beside it when photos alone could be sent.
 * [recording], while a voice message is recorded or waits, takes the text's place.
 */
@Immutable
data class ComposerState(
    val text: String,
    val canAttach: Boolean,
    val think: ThinkLevel?,
    val busy: Boolean,
    val hasAttachment: Boolean = false,
    val canRecord: Boolean = false,
    val recording: RecordingState? = null,
    val canTalk: Boolean = false,
    /** Dictation under way (D140): its words and levels replace the field until it is done. */
    val dictation: DictationBar? = null,
    /** The one-time line by the mic that a hold records a voice message (D192). */
    val micHint: Boolean = false,
    /** The **+** opens a menu (a photo, and more) rather than the photo picker: it is named for that. */
    val attachMenu: Boolean = false,
    /** An attached document is still being read: send waits for it. */
    val reading: Boolean = false,
) {
    /** Send can act: there is something to send and none of it is [reading], or a reply is coming and it is stop. */
    val canAct: Boolean get() = busy || (!reading && (text.isNotBlank() || hasAttachment))

    /** The mic shows: the model hears, nothing is typed, no reply is coming and nothing is being recorded. */
    val showsMic: Boolean get() = canRecord && recording == null && dictation == null && !busy && text.isEmpty()

    /**
     * The voice-mode button shows in send's place (D100): the model speaks, and there is nothing to send, no reply is
     * coming and nothing is being recorded.
     */
    val showsTalk: Boolean
        get() = canTalk && !inMicSession && !busy && text.isEmpty() && !hasAttachment

    /** A voice message is recorded or waits, or dictation is under way. */
    private val inMicSession: Boolean get() = recording != null || dictation != null

    /** The one-time line shows, beside the mic it is about. */
    internal val showsMicHint: Boolean get() = micHint && showsMic

    /** The mic's slot is in the row: for the mic, or for what finishes what it started (D192). */
    internal val hasMicSlot: Boolean get() = showsMic || inMicSession

    /**
     * The slot after the mic's (voice mode's, or send's beside photos) stays empty while the mic is used, so that the
     * mic's slot keeps its place under the finger (D192).
     */
    internal val keepsTrailingSlot: Boolean get() = inMicSession && (canTalk || hasAttachment)
}

/**
 * What the message bar's voice controls do. A tap on the mic dictates (D140); a hold records a voice message, which is
 * sent when the finger lifts, thrown away when it slides to the start, and goes on without it when it slides up (D192).
 */
@Immutable
data class ComposerVoiceActions(
    /** A tap on the mic; null without dictation, where a tap only asks for the line by the mic ([onMicHint]). */
    val onDictate: (() -> Unit)?,
    val onFinishDictation: () -> Unit,
    val onDiscardDictation: () -> Unit,
    /** The mic is held: records, and says whether a recording started (not while the microphone must be allowed). */
    val onHold: () -> Boolean,
    /** The mic's record action, with no finger to lift: records until [onDiscard] or [onSend]. */
    val onRecord: () -> Unit,
    /** The finger that held the recording lifted: it is sent if something was said. */
    val onRecordRelease: () -> Unit,
    /** The system took the touch that held the recording: it stops, and waits for [onDiscard] or [onSend]. */
    val onRecordInterrupted: () -> Unit,
    /** Throws the recording away, and says whether it did: not one that is being sent or dropped already. */
    val onDiscard: () -> Boolean,
    /** Sends a recording no finger holds, as it is. */
    val onSend: () -> Unit,
    /** Shows the line by the mic ([ComposerState.micHint]). */
    val onMicHint: () -> Unit = {},
    /** Opens voice mode (D100). */
    val onTalk: () -> Unit = {},
) {
    companion object {
        val None = ComposerVoiceActions(null, {}, {}, { false }, {}, {}, {}, { false }, {})
    }
}

/**
 * The message bar: the text on top, a row of buttons under it (the layout of the leading chat apps, whose composers
 * grow into a text area over a tool row). One outlined surface with a 28 dp corner (Material's extra large). The text
 * starts 16 dp from the edge, 16 dp below the top, and grows to six lines; it starts each sentence with a capital, as a
 * messaging app's field does. 14 dp under the text (8 dp of padding and the 6 dp the 36 dp circle leaves in its
 * target) is the row of buttons: **+** at the start and,
 * at the end, a **Think** icon (when the model can think) just left of send (stop while a reply is coming). All
 * three are 36 dp circles with 20 dp glyphs in 48 dp targets, 10 dp from the bar's edge and 12 dp from each other, so
 * they sit concentric with the corner (18 + 10 = 28). Think is a lightbulb: a quiet circle when off, filled with the
 * accent when on (its level is in its description and in the menu it opens); send is quiet while there is nothing
 * to send and filled with the accent when it can act (D73, D125).
 * The bar is as wide as its parent: a screen puts it on the gutter.
 *
 * [document], when there is one, has a line of its own. [attachments], when there are any, sit inside the bar above the
 * text: the bar grows to hold them, so a picture reads as part of the message being written and not as something
 * already sent. They start 16 dp from the bar's top and sides (a 12 dp-cornered thumbnail there is concentric with the
 * bar's 28 dp corner) and scroll sideways when many.
 */
@Composable
fun Composer(
    state: ComposerState,
    placeholder: String,
    onTextChange: (String) -> Unit,
    onSend: () -> Unit,
    onStop: () -> Unit,
    onAttach: () -> Unit,
    onThink: () -> Unit,
    modifier: Modifier = Modifier,
    attachments: (@Composable () -> Unit)? = null,
    document: (@Composable () -> Unit)? = null,
    voice: ComposerVoiceActions = ComposerVoiceActions.None,
) = ComposerBar(
    state,
    placeholder,
    onTextChange,
    onSend,
    onStop,
    onAttach,
    onThink,
    rememberMicGesture(),
    modifier,
    attachments,
    document,
    voice,
)

/** [Composer] over its [mic]'s touch, which a sample can show held. */
@Composable
internal fun ComposerBar(
    state: ComposerState,
    placeholder: String,
    onTextChange: (String) -> Unit,
    onSend: () -> Unit,
    onStop: () -> Unit,
    onAttach: () -> Unit,
    onThink: () -> Unit,
    mic: MicGesture,
    modifier: Modifier = Modifier,
    attachments: (@Composable () -> Unit)? = null,
    document: (@Composable () -> Unit)? = null,
    voice: ComposerVoiceActions = ComposerVoiceActions.None,
) {
    val shown = shownRecording(state, mic)
    // false where there is nothing to throw away, so that the bar never says it threw away what is being sent
    val discard = {
        val discarded = voice.onDiscard() && shown.look != null
        if (discarded) mic.discard(shown.look)
        discarded
    }
    Box(modifier.fillMaxWidth()) {
        Column(Modifier.fillMaxWidth().barSurface()) {
            // only what grows animates: an animated size clips its content, and the buttons below must keep their whole
            // 48 dp targets while the text area grows, or an accessibility check then reads them smaller
            Column(Modifier.animateContentSize(tween(DemoMotion.STANDARD_MILLIS, easing = DemoMotion.standard))) {
                // on a line of its own, as wide as the bar: beside what scrolls sideways its ✕ could be out of sight.
                // The field under it takes touches from 48 dp round its one line, so there is room under the ✕
                if (document != null) {
                    Box(
                        Modifier.fillMaxWidth().padding(
                            start = DemoSpacing.item,
                            end = DemoSpacing.item,
                            top = DemoSpacing.item,
                            bottom = if (attachments == null) DemoSpacing.block else DemoSpacing.none,
                        ),
                    ) { document() }
                }
                if (attachments != null) {
                    Box(
                        Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState())
                            .padding(start = DemoSpacing.item, end = DemoSpacing.item, top = DemoSpacing.item),
                    ) { attachments() }
                }
                BarText(
                    state,
                    placeholder,
                    onTextChange,
                    mic,
                    shown,
                    Modifier
                        .fillMaxWidth()
                        .padding(
                            start = DemoSpacing.item,
                            end = DemoSpacing.item,
                            top = if (attachments != null || document != null) DemoSpacing.block else DemoSpacing.item,
                            // 8 dp here and the 6 dp a 36 dp circle leaves in its 48 dp target: the buttons sit 14 dp
                            // under the text, and the bar keeps the height it had with 40 dp circles
                            bottom = DemoSpacing.block,
                        ),
                )
                if (state.showsMicHint) {
                    MicHint(
                        Modifier
                            .fillMaxWidth()
                            .padding(start = DemoSpacing.item, end = DemoSpacing.item, bottom = DemoSpacing.block),
                    )
                }
            }
            // 4 dp round the 48 dp targets: a 36 dp circle is 10 dp from the bar's bottom, start and end
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(start = IconButtonInset, end = IconButtonInset, bottom = IconButtonInset),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                BarMiddle(state, voice, mic, shown, { discard() }, onAttach, onThink)
                BarEnd(state, voice, mic, discard, onSend, onStop)
            }
        }
        if (shown.held) {
            // over the bar, which cuts what it holds to its shape
            HeldMic(
                mic,
                live = shown.live,
                Modifier
                    .align(Alignment.BottomEnd)
                    .padding(end = IconButtonInset + trailingRoom(state), bottom = IconButtonInset),
            )
        }
    }
}

/** The recording the bar shows ([look], null for none), and whether the hold's layout is up ([holdsPlace]). */
@Immutable
private data class ShownRecording(val look: RecordingLook?, val holdsPlace: Boolean) {
    val held: Boolean get() = look?.held == true
    val live: Boolean get() = look?.state?.live == true
}

/**
 * [state]'s recording as the bar shows it under [mic]'s touch. A hold's layout stays until what it let go of has been
 * sent or dropped, so it changes once and not twice.
 */
private fun shownRecording(state: ComposerState, mic: MicGesture): ShownRecording {
    val recording = state.recording ?: return ShownRecording(look = null, holdsPlace = false)
    val holdsPlace = mic.isHeld || (recording.settling && mic.hold == MicHold.Released)
    return ShownRecording(RecordingLook(recording, mic.isHeld, endRoom(state, holdsPlace)), holdsPlace)
}

/** Over a chat's page, a panel of glass like the bar's chips (D148); elsewhere a raised surface. */
@Composable
private fun Modifier.barSurface(): Modifier {
    val colors = LocalDemoColors.current
    val shape = DemoShapes.composer
    val backdrop = LocalBackdrop.current
    return if (backdrop != null) {
        glass(backdrop, LocalGlass.current.panel, DemoShapes.radiusExtraLarge).clip(shape)
    } else {
        softShadow(shape, colors, DemoElevation.composer)
            .clip(shape)
            .background(colors.surface)
            .border(DemoSize.hairline, colors.hairline, shape)
    }
}

/**
 * The bar's text area, each thing in it laid out by [modifier]: the field, or the recording or dictation in its
 * place.
 */
@Composable
private fun BarText(
    state: ComposerState,
    placeholder: String,
    onTextChange: (String) -> Unit,
    mic: MicGesture,
    shown: ShownRecording,
    modifier: Modifier,
) {
    val leaving = rememberLeaving(mic.discarded.takeIf { shown.look == null })
    Box {
        // under a hold the field stays, unseen, and keeps the keyboard open: closing, it would take the bar, and the
        // lock over it, away from the finger
        if (shown.holdsPlace || (shown.look == null && state.dictation == null)) {
            val unseen = if (shown.holdsPlace) Modifier.alpha(0f).clearAndSetSemantics {} else Modifier
            Box(unseen.graphicsLayer { alpha = leaving?.progress ?: 1f }) {
                MessageField(state, placeholder, if (shown.holdsPlace) NoText else onTextChange, modifier)
            }
        }
        when {
            shown.look != null -> RecordingLine(shown.look, modifier)
            state.dictation != null -> DictationLine(state.dictation, modifier)
        }
        if (shown.held && shown.live) {
            Box(Modifier.matchParentSize().then(modifier), contentAlignment = Alignment.CenterEnd) {
                // from the text's end to the middle of the mic under it
                val toMic = IconButtonInset + DemoSize.target / 2 + trailingRoom(state) - DemoSpacing.item
                LockArrow(mic, Modifier.padding(end = toMic - DemoSize.iconSmall / 2))
            }
        }
        if (leaving != null) LeavingLine(leaving, modifier)
    }
}

/** The row up to the mic's slot: what a hold can do, or the row's start, the room after it and Think. */
@Composable
private fun RowScope.BarMiddle(
    state: ComposerState,
    voice: ComposerVoiceActions,
    mic: MicGesture,
    shown: ShownRecording,
    onDiscard: () -> Unit,
    onAttach: () -> Unit,
    onThink: () -> Unit,
) {
    when {
        shown.held -> {
            SlideToCancel(mic, onDiscard, Modifier.weight(1f))
        }

        // sliding does nothing any more, and nothing else comes back until the recording has gone
        shown.holdsPlace -> {
            Spacer(Modifier.weight(1f))
        }

        else -> {
            BarStart(state, voice, onDiscard, onAttach)
            Discarded(mic, state, Modifier.weight(1f))
            if (state.think != null) ThinkButton(state.think, onThink)
        }
    }
}

/** What the recording's line leaves free at its end while [held]: the mic's way up to its lock. */
private fun endRoom(state: ComposerState, held: Boolean): Dp =
    if (held) DemoSize.target + trailingRoom(state) else DemoSpacing.none

/** The slot after the mic's, kept empty while the mic is used. */
private fun trailingRoom(state: ComposerState): Dp = if (state.keepsTrailingSlot) DemoSize.target else DemoSpacing.none

/** A recording thrown away, on its way out, its [progress] from 0 to 1. */
@Stable
private class Leaving(val look: RecordingLook) {
    private val out = Animatable(0f)
    val progress: Float get() = out.value

    suspend fun go() = out.animateTo(1f, tween(DemoMotion.STANDARD_MILLIS, easing = DemoMotion.standard))
}

/** Sends [look], a recording just thrown away, out of the bar; nothing moves with animations off. */
@Composable
private fun rememberLeaving(look: RecordingLook?): Leaving? {
    val still = animationsDisabled()
    val leaving = remember(look, still) { look?.takeUnless { still }?.let(::Leaving) }
    LaunchedEffect(leaving) { leaving?.go() }
    return leaving
}

/**
 * A recording thrown away slides out to the start, where the finger took it, looking as it did. It takes no room and
 * says nothing: it is gone already.
 */
@Composable
private fun BoxScope.LeavingLine(leaving: Leaving, modifier: Modifier) {
    val toStart = if (LocalLayoutDirection.current == LayoutDirection.Rtl) 1 else -1
    Box(
        Modifier
            .matchParentSize()
            .clearAndSetSemantics {}
            .graphicsLayer {
                translationX = toStart * leaving.progress * size.width
                alpha = 1f - leaving.progress
            },
    ) { RecordingLine(leaving.look, modifier) }
}

/** The field under a hold takes no text. */
private val NoText: (String) -> Unit = {}

/** The row's start: ✕ while the mic is used, or the **+**. */
@Composable
private fun BarStart(state: ComposerState, voice: ComposerVoiceActions, onDiscard: () -> Unit, onAttach: () -> Unit) {
    val recording = state.recording
    when {
        // it is being sent or dropped, so there is nothing to throw away
        recording?.settling == true -> {
            Spacer(Modifier.size(DemoSize.target))
        }

        recording != null -> {
            BarButton(DemoIcons.Close, stringResource(R.string.ds_discard_recording), onDiscard)
        }

        state.dictation != null -> {
            BarButton(DemoIcons.Close, stringResource(R.string.ds_discard_dictation), voice.onDiscardDictation)
        }

        state.canAttach -> {
            AttachButton(state.attachMenu, onAttach)
        }
    }
}

/** Think: a quiet circle when off, filled with the accent when on (D73). */
@Composable
private fun ThinkButton(level: ThinkLevel, onThink: () -> Unit) {
    val colors = LocalDemoColors.current
    val on = level != ThinkLevel.Off
    BarIconButton(onClick = onThink, label = thinkLabel(level)) {
        BarCircle(if (on) colors.accent else colors.hairline) {
            BarGlyph(DemoIcons.Think, if (on) colors.onAccent else colors.ink)
        }
    }
}

/** The **+**: named for the menu it opens ([ComposerState.attachMenu]), else for the photo picker. */
@Composable
private fun AttachButton(menu: Boolean, onAttach: () -> Unit) {
    BarButton(DemoIcons.Plus, stringResource(if (menu) R.string.ds_attach_menu else R.string.ds_attach), onAttach)
}

/**
 * The bar's end: the mic's slot (D76, D192), then voice mode's button (D100), or send, which the mic alone replaces
 * while there is nothing to send.
 */
@Composable
private fun BarEnd(
    state: ComposerState,
    voice: ComposerVoiceActions,
    mic: MicGesture,
    onDiscard: () -> Boolean,
    onSend: () -> Unit,
    onStop: () -> Unit,
) {
    if (state.hasMicSlot) MicSlot(state, voice, mic, onDiscard)
    when {
        state.keepsTrailingSlot -> {
            Spacer(Modifier.size(DemoSize.target))
        }

        state.showsTalk -> {
            BarFilledButton(DemoIcons.VoiceMode, stringResource(R.string.ds_voice_mode), voice.onTalk)
        }

        !state.hasMicSlot || state.hasAttachment -> {
            SendButton(state, onSend, onStop)
        }
    }
}

/** The bar's text: body type, sentences capitalised, up to six lines, the [placeholder] while empty. */
@Composable
private fun MessageField(
    state: ComposerState,
    placeholder: String,
    onTextChange: (String) -> Unit,
    modifier: Modifier,
) {
    val colors = LocalDemoColors.current
    BasicTextField(
        value = state.text,
        onValueChange = onTextChange,
        modifier = modifier,
        textStyle = DemoType.body.copy(color = colors.ink),
        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
        cursorBrush = SolidColor(colors.accent),
        maxLines = 6,
        decorationBox = { field ->
            Box {
                if (state.text.isEmpty()) {
                    Text(placeholder, color = colors.muted, style = DemoType.body, maxLines = 1)
                }
                field()
            }
        },
    )
}

/** Send, which fills with the accent when it can act and cross-fades into stop while a reply is coming (D73, D125). */
@Composable
private fun SendButton(state: ComposerState, onSend: () -> Unit, onStop: () -> Unit) {
    val colors = LocalDemoColors.current
    val busy = state.busy
    BarIconButton(onClick = if (busy) onStop else onSend, enabled = state.canAct) {
        // filled with the accent when it can act; the hairline's tonal circle with muted ink when there
        // is nothing to send. The fill eases between the two, and send cross-fades into stop, so it changes
        // in place
        val fill by animateColorAsState(
            if (state.canAct) colors.accent else colors.hairline,
            tween(DemoMotion.STANDARD_MILLIS, easing = DemoMotion.standard),
            label = "send fill",
        )
        val tint by animateColorAsState(
            if (state.canAct) colors.onAccent else colors.muted,
            tween(DemoMotion.STANDARD_MILLIS, easing = DemoMotion.standard),
            label = "send tint",
        )
        BarCircle(fill) {
            Crossfade(busy, animationSpec = tween(DemoMotion.SWAP_MILLIS), label = "send or stop") { stop ->
                Icon(
                    if (stop) DemoIcons.Stop else DemoIcons.Send,
                    contentDescription = stringResource(if (stop) R.string.ds_stop else R.string.ds_send),
                    tint = tint,
                    modifier = Modifier.size(DemoSize.barGlyph),
                )
            }
        }
    }
}

/** A tonal button of the bar (+, ✕): an ink glyph on the hairline's circle, named [label]. */
@Composable
private fun BarButton(icon: ImageVector, label: String, onClick: () -> Unit) {
    val colors = LocalDemoColors.current
    BarIconButton(onClick = onClick, label = label) {
        BarCircle(colors.hairline) { BarGlyph(icon, colors.ink) }
    }
}

/** A button of the bar filled with the accent, named [label]; quiet, as send is, while not [enabled]. */
@Composable
internal fun BarFilledButton(icon: ImageVector, label: String, onClick: () -> Unit, enabled: Boolean = true) {
    val colors = LocalDemoColors.current
    BarIconButton(onClick = onClick, enabled = enabled, label = label) {
        BarCircle(if (enabled) colors.accent else colors.hairline) {
            BarGlyph(icon, if (enabled) colors.onAccent else colors.muted)
        }
    }
}

/** A 36 dp circle of the bar's button row, filled with [fill]. */
@Composable
internal fun BarCircle(fill: Color, modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    Box(
        modifier.size(DemoSize.barCircle).background(fill, CircleShape),
        contentAlignment = Alignment.Center,
    ) { content() }
}

/** A glyph in a [BarCircle], whose button carries the name. */
@Composable
internal fun BarGlyph(icon: ImageVector, tint: Color) {
    Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(DemoSize.barGlyph))
}

/** The bar's edge beside a button: 4 dp, so the 36 dp circle in its 48 dp target is 10 dp from the edge. */
private val IconButtonInset = DemoSpacing.inline

/**
 * An icon button of the bar: its 36 dp circle centered in a 48 dp touch target, the way Material's `IconButton` is,
 * with the press clipped to the circle so no larger ring shows. It sits in the button row under the text.
 */
@Composable
private fun BarIconButton(
    onClick: () -> Unit,
    enabled: Boolean = true,
    /** The button's name, when its glyph carries none. */
    label: String? = null,
    content: @Composable () -> Unit,
) {
    Box(
        Modifier
            .minimumInteractiveComponentSize()
            .size(DemoSize.barCircle)
            .clip(CircleShape)
            .then(if (label != null) Modifier.semantics { contentDescription = label } else Modifier)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) { content() }
}

@Composable
private fun thinkLabel(level: ThinkLevel): String =
    when (level) {
        ThinkLevel.Off -> stringResource(R.string.ds_think)
        ThinkLevel.Quick -> stringResource(R.string.ds_think_with_level, stringResource(R.string.ds_think_quick))
        ThinkLevel.Balanced -> stringResource(R.string.ds_think_with_level, stringResource(R.string.ds_think_balanced))
        ThinkLevel.Deep -> stringResource(R.string.ds_think_with_level, stringResource(R.string.ds_think_deep))
    }
