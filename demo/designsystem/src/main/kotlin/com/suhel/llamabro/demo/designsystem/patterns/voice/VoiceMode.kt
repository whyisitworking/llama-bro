package com.suhel.llamabro.demo.designsystem.patterns.voice

import android.content.res.Resources
import androidx.annotation.StringRes
import androidx.compose.animation.Crossfade
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import com.suhel.llamabro.demo.designsystem.R
import com.suhel.llamabro.demo.designsystem.components.DemoIcons
import com.suhel.llamabro.demo.designsystem.components.FullScreenDialog
import com.suhel.llamabro.demo.designsystem.components.IconAction
import com.suhel.llamabro.demo.designsystem.foundation.DemoMotion
import com.suhel.llamabro.demo.designsystem.foundation.DemoSize
import com.suhel.llamabro.demo.designsystem.foundation.DemoSpacing
import com.suhel.llamabro.demo.designsystem.foundation.DemoType
import com.suhel.llamabro.demo.designsystem.foundation.LocalDemoColors
import com.suhel.llamabro.demo.designsystem.foundation.Untranslated
import com.suhel.llamabro.demo.designsystem.foundation.animationsDisabled
import kotlin.math.roundToInt

/** Where a voice conversation is (D100, D191). */
enum class VoicePhase { Opening, Listening, Thinking, Speaking, Idle }

/** Why the microphone is off (D191): the person muted it, it was quiet for two minutes, too noisy, or it failed. */
enum class MicOff { You, Quiet, Noise, Problem }

/**
 * What the voice view shows (D100, D191): the [model]'s name and its [voice] (null when the model has none to name),
 * the [phase], the voice's [level] (0 to 1: the microphone's while listening, the reply's while speaking), the
 * person's last words when captioned ([userWords]), the reply's [caption] so far, and a quiet [note] (that voice mode
 * starts fresh, without the chat's earlier messages) above the words. The microphone is [micOn], or off for [mutedBy];
 * while [hearing], a turn has started and a pause will send it.
 */
@Immutable
data class VoiceViewState(
    val model: String,
    val voice: String?,
    val phase: VoicePhase,
    val level: Float = 0f,
    val userWords: String? = null,
    val caption: String = "",
    val note: String? = null,
    val mutedBy: MicOff? = null,
    val hearing: Boolean = false,
    /** How many minutes of quiet mute the microphone, for the line that says so (the ear's limit, D191). */
    val quietMinutes: Int = 2,
) {
    /** Whether the microphone is on: derived from [mutedBy], so the two can't disagree. */
    val micOn: Boolean get() = mutedBy == null
}

/** What the voice view's controls do (D191): close it, turn the microphone on or off, and stop the reply (the logo). */
@Immutable
data class VoiceViewActions(val onClose: () -> Unit, val onMic: (on: Boolean) -> Unit, val onStopReply: () -> Unit)

/** The logo's test tag: the view's tests find it by where it is. */
internal const val VOICE_LOGO_TAG = "voice_logo"

/** Whether the logo stops the reply now: only while the model thinks or speaks. */
internal val VoiceViewState.stoppable: Boolean get() = phase == VoicePhase.Thinking || phase == VoicePhase.Speaking

/**
 * Voice mode's full-screen view (demo design §4.8, D100, D191). A top bar with close at the start and the model and
 * its voice centred; the logo, which stops the reply while the model thinks or speaks, with one muted state line under
 * it; the person's last words, pinned as one line, and the reply's caption under that, centred, the caption's older
 * sentences muted and fading at the top; and at the bottom the microphone toggle, centred, with a hint under it. A
 * [notice] (a limit line: the model didn't load, the microphone was refused) sits on the gutter above the toggle and
 * takes the hint's place. In a window shorter than [DemoSize.voiceTwoPaneHeight] (a phone on its side) the logo and its
 * line sit beside the words, the toggle and the hint.
 */
@Composable
internal fun VoiceView(
    state: VoiceViewState,
    actions: VoiceViewActions,
    modifier: Modifier = Modifier,
    notice: (@Composable () -> Unit)? = null,
) {
    val colors = LocalDemoColors.current
    BoxWithConstraints(
        modifier
            .fillMaxSize()
            .background(colors.canvas)
            .statusBarsPadding()
            .navigationBarsPadding(),
    ) {
        val onStop = if (state.stoppable) actions.onStopReply else null
        val beside = maxHeight < DemoSize.voiceTwoPaneHeight
        Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally) {
            VoiceTopBar(state.model, state.voice, actions.onClose)
            if (beside) {
                BesideTheWords(state, actions, onStop, notice, Modifier.weight(1f))
            } else {
                Above(state, actions, onStop, notice, Modifier.weight(1f))
            }
        }
    }
}

/**
 * The portrait column: the logo, its line, the words, the toggle and the hint, one under another. The logo's place
 * depends on the window, the font and the note's text (the same for a whole session), never on the rest of the state:
 * it sits where [LOGO_ABOVE_SHARE] of the room around it puts it, or higher when the worst case below it (a note of two
 * lines or as it wraps, a question, a full [CAPTION_MIN_LINES] of the reply, the tallest hint) would not fit under it.
 * What is below then gives way to whatever the state brings (a notice, a longer line, a larger font): the reply first,
 * in whole lines. When even that is not enough, the column scrolls, so that nothing is drawn over anything else.
 */
@Composable
private fun Above(
    state: VoiceViewState,
    actions: VoiceViewActions,
    onStop: (() -> Unit)?,
    notice: (@Composable () -> Unit)?,
    modifier: Modifier = Modifier,
) {
    val wordsModifier =
        Modifier.widthIn(max = DemoSize.contentMaxWidth).fillMaxWidth().padding(horizontal = DemoSpacing.section)
    val measurer = rememberTextMeasurer()
    BoxWithConstraints(modifier.fillMaxWidth()) {
        val available = constraints.maxHeight
        Box(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
            Layout(
                content = {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        VoiceOrb(state.phase, state.level, onStop)
                        Spacer(Modifier.height(DemoSpacing.hero))
                    }
                    StateLine(state)
                    Pinned(state.note, state.userWords, wordsModifier.padding(top = DemoSpacing.hero))
                    Caption(state.caption, wordsModifier)
                    Box(Modifier.padding(top = if (notice == null) DemoSpacing.none else DemoSpacing.section)) {
                        Notice(notice)
                    }
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        // the words end a section above the toggle
                        Spacer(Modifier.height(DemoSpacing.section))
                        MicToggle(state.micOn, state.hearing, actions.onMic)
                        // a notice already says what to do (its action), so the hint hides behind it rather than
                        // crowd it; the hint's room stays, so that the toggle is where it is in every state
                        Hint(state, visible = notice == null)
                        Spacer(Modifier.height(DemoSpacing.section))
                    }
                },
                modifier = Modifier.fillMaxWidth(),
            ) { measurables, constraints ->
                val width = constraints.maxWidth
                val loose = Constraints(maxWidth = width)
                val logo = measurables[0].measure(loose)
                val line = measurables[1].measure(loose)
                val pinned = measurables[2].measure(loose)
                val noticed = measurables[4].measure(loose)
                val controls = measurables[5].measure(loose)
                val fixed = logo.height + line.height + pinned.height + noticed.height + controls.height
                // the place of the logo: of the window, the font and the note, never of the rest of the state
                val noteRoom = minOf(width, DemoSize.contentMaxWidth.roundToPx()) - 2 * DemoSpacing.section.roundToPx()
                val note =
                    state.note?.let {
                        measurer
                            .measure(
                                it,
                                DemoType.bodySmall,
                                constraints = Constraints(maxWidth = noteRoom.coerceAtLeast(0)),
                            ).size.height
                    } ?: 0
                val worstBelow =
                    worstStateLine() + worstPinned(note) + CAPTION_MIN_LINES * captionLineHeight() + controls.height
                val above =
                    (LOGO_ABOVE_SHARE * (available - logo.height))
                        .coerceAtMost(available - logo.height - worstBelow)
                        .coerceAtLeast(0f)
                        .roundToInt()
                val room = available - above - fixed
                // the reply gets what is left, in whole lines; with nothing left the column is taller than the window
                val shown =
                    if (room >= 0) {
                        room
                    } else {
                        minOf(
                            measurables[3].maxIntrinsicHeight(width),
                            (CAPTION_MIN_LINES * captionLineHeight()).roundToInt(),
                        )
                    }
                val caption = measurables[3].measure(Constraints(maxWidth = width, maxHeight = shown))
                val height = maxOf(available, above + fixed + caption.height)
                layout(width, height) {
                    var y = above
                    for (placeable in listOf(logo, line, pinned, caption)) {
                        placeable.place((width - placeable.width) / 2, y)
                        y += placeable.height
                    }
                    // the controls stay at the bottom, and a notice sits on them, whatever is between them and the logo
                    controls.place((width - controls.width) / 2, height - controls.height)
                    noticed.place((width - noticed.width) / 2, height - controls.height - noticed.height)
                }
            }
        }
    }
}

/** The state line in the worst case: two lines of the label's size. */
private fun Density.worstStateLine(): Float = 2 * DemoType.label.lineHeight.toPx()

/**
 * What is pinned above the reply in the worst case: its gap, a note (of [note] pixels as it wraps now, and of two lines
 * at least, so that the reserve is the same with and without one) and the person's words of one line.
 */
private fun Density.worstPinned(note: Int): Float =
    DemoSpacing.hero.toPx() +
        maxOf(2 * DemoType.bodySmall.lineHeight.toPx(), note.toFloat()) + DemoSpacing.item.toPx() +
        DemoType.bodyMedium.lineHeight.toPx() + DemoSpacing.item.toPx()

/**
 * Of the room in the portrait column that is not the logo's own (its height and the gap under it), this share is above
 * the logo: a little above the middle, near where the eye rests, and not a function of what is below it.
 */
private const val LOGO_ABOVE_SHARE = 0.3f

/** The reply's lines that the logo leaves room for in the worst case, however large the font: it is the point. */
private const val CAPTION_MIN_LINES = 5

/** One line of the reply's caption in pixels, at the font it is drawn in (its scale is capped). */
private fun Density.captionLineHeight(): Float =
    DemoType.voiceCaption.lineHeight.value * density * minOf(fontScale, CAPTION_MAX_FONT_SCALE)

/**
 * A short window: the logo and its line in the start two fifths, the words, the toggle and the hint in the end three,
 * as one block centred in its height.
 */
@Composable
private fun BesideTheWords(
    state: VoiceViewState,
    actions: VoiceViewActions,
    onStop: (() -> Unit)?,
    notice: (@Composable () -> Unit)?,
    modifier: Modifier = Modifier,
) {
    Row(modifier.widthIn(max = DemoSize.contentMaxWidth * 2)) {
        Column(
            Modifier.weight(BESIDE_LOGO_SHARE).fillMaxHeight(),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            VoiceOrb(state.phase, state.level, onStop)
            Spacer(Modifier.height(DemoSpacing.hero))
            StateLine(state)
        }
        Column(
            Modifier.weight(1f - BESIDE_LOGO_SHARE).fillMaxHeight(),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            VoiceWords(
                state.note,
                state.userWords,
                state.caption,
                Modifier
                    .weight(1f, fill = false)
                    .fillMaxWidth()
                    .padding(horizontal = DemoSpacing.gutter)
                    .padding(bottom = DemoSpacing.section),
            )
            Notice(notice)
            MicToggle(state.micOn, state.hearing, actions.onMic)
            Hint(state, visible = notice == null)
            Spacer(Modifier.height(DemoSpacing.item))
        }
    }
}

/** The share of a short window's width that the logo and its line take. */
private const val BESIDE_LOGO_SHARE = 0.4f

/** The one muted line under the logo: where the conversation is, or why the microphone is off. */
@Composable
private fun StateLine(state: VoiceViewState) {
    Text(
        line(LocalResources.current, state),
        Modifier.padding(horizontal = DemoSpacing.gutter).semantics { liveRegion = LiveRegionMode.Polite },
        color = LocalDemoColors.current.muted,
        style = DemoType.label,
        textAlign = TextAlign.Center,
    )
}

/**
 * The line under the toggle: what the person can do now. It wraps at a large font and is never cut. Every hint is laid
 * out one on another, so that its room is the tallest one's and what is above or below it never moves with the state;
 * only the current one is seen, and none while a notice takes its place ([visible] false).
 */
@Composable
private fun Hint(state: VoiceViewState, visible: Boolean, modifier: Modifier = Modifier) {
    val current = hint(state)
    Box(
        modifier
            .widthIn(max = DemoSize.contentMaxWidth)
            .padding(start = DemoSpacing.gutter, end = DemoSpacing.gutter, top = DemoSpacing.block),
        contentAlignment = Alignment.TopCenter,
    ) {
        for (id in ALL_HINTS) {
            val shown = visible && id == current
            Text(
                stringResource(id),
                if (shown) Modifier else Modifier.alpha(0f).clearAndSetSemantics {},
                color = LocalDemoColors.current.muted,
                style = DemoType.bodySmall,
                textAlign = TextAlign.Center,
            )
        }
    }
}

/** Every hint [hint] can give. */
private val ALL_HINTS =
    listOf(
        R.string.ds_voice_hint_opening,
        R.string.ds_voice_hint_listen,
        R.string.ds_voice_hint_hearing,
        R.string.ds_voice_hint_stop,
        R.string.ds_voice_hint_interrupt,
        R.string.ds_voice_hint_muted,
    )

@Composable
private fun Notice(notice: (@Composable () -> Unit)?) {
    if (notice != null) {
        Box(
            Modifier
                .widthIn(max = DemoSize.contentMaxWidth)
                .fillMaxWidth()
                .padding(horizontal = DemoSpacing.gutter, vertical = DemoSpacing.block),
        ) { notice() }
    }
}

@Composable
private fun VoiceTopBar(model: String, voice: String?, onClose: () -> Unit) {
    val colors = LocalDemoColors.current
    // the room of the title and the voice line, at this font, whether the voice is known or not, so that nothing under
    // the bar moves when it is; one touch target tall at least
    val twoLines =
        with(LocalDensity.current) { DemoType.label.lineHeight.toDp() + DemoType.bodySmall.lineHeight.toDp() } +
            DemoSpacing.block * 2
    Box(
        Modifier
            .fillMaxWidth()
            .heightIn(
                min = maxOf(DemoSize.topBar, twoLines),
            ).padding(horizontal = DemoSpacing.inline),
    ) {
        IconAction(
            DemoIcons.Close,
            stringResource(R.string.ds_voice_close),
            onClose,
            Modifier.align(Alignment.CenterStart),
        )
        // centred in the bar, so the title alone sits on the close button's centre
        Column(
            Modifier.align(Alignment.Center).padding(horizontal = DemoSize.target, vertical = DemoSpacing.block),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(model, color = colors.ink, style = DemoType.label, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (voice != null) {
                Text(
                    stringResource(R.string.ds_voice_name, voice),
                    color = colors.muted,
                    style = DemoType.bodySmall,
                    maxLines = 1,
                )
            }
        }
    }
}

/**
 * What was said, centred: the quiet [note], then the person's last words as one muted line, cut at its start when it is
 * long, since the end of a question is what the reply answers. Pinned above the reply, so it is always there (also in a
 * short window, where the reply scrolls the most). Then the reply's [Caption].
 */
@Composable
private fun VoiceWords(note: String?, userWords: String?, caption: String, modifier: Modifier = Modifier) {
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        Pinned(note, userWords, Modifier)
        Caption(caption, Modifier.weight(1f, fill = false))
    }
}

/** The note and the person's last words, centred, each a line or two at most; nothing when there is neither. */
@Composable
private fun Pinned(note: String?, userWords: String?, modifier: Modifier = Modifier) {
    val colors = LocalDemoColors.current
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        if (note != null) {
            Text(
                note,
                Modifier.fillMaxWidth().padding(bottom = DemoSpacing.item),
                color = colors.muted,
                style = DemoType.bodySmall,
                textAlign = TextAlign.Center,
            )
        }
        if (userWords != null) Question(userWords, Modifier.fillMaxWidth().padding(bottom = DemoSpacing.item))
    }
}

/** The person's last words as one muted line; when too long, cut at whole words from the start, after an ellipsis. */
@Composable
private fun Question(text: String, modifier: Modifier = Modifier) {
    val measurer = rememberTextMeasurer()
    val style = DemoType.bodyMedium
    BoxWithConstraints(modifier) {
        val room = constraints.maxWidth
        val shown =
            remember(text, room, style) {
                cutAtWords(text) { candidate ->
                    !measurer
                        .measure(
                            candidate,
                            style,
                            softWrap = false,
                            maxLines = 1,
                            constraints = Constraints(maxWidth = room),
                        ).didOverflowWidth
                }
            }
        Text(
            shown,
            Modifier.fillMaxWidth(),
            color = LocalDemoColors.current.muted,
            style = style,
            textAlign = TextAlign.Center,
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

private val WHITESPACE = Regex("\\s+")

/**
 * [text] as it is when it [fits] one line, else its last words after an ellipsis, as many as fit: whole words, and the
 * ellipsis sits against the first with no space. The last word alone when not even that fits.
 */
internal fun cutAtWords(text: String, fits: (String) -> Boolean): String {
    if (fits(text)) return text
    val words = text.trim().split(WHITESPACE)
    for (first in 1 until words.size) {
        val cut = "…" + words.drop(first).joinToString(" ")
        if (fits(cut)) return cut
    }
    return "…" + words.last()
}

/**
 * The reply's caption in [DemoType.voiceCaption], centred, at no more than [CAPTION_MAX_FONT_SCALE] times the font: its
 * last sentence in ink, the ones before it muted. Scrolled to its end; it is shown in whole lines only, so that the
 * line the scroll cuts is never a sliver, and when it has scrolled, its first line fades out whole.
 */
@Composable
private fun Caption(caption: String, modifier: Modifier = Modifier) {
    if (caption.isEmpty()) {
        Box(modifier)
        return
    }
    val density = LocalDensity.current
    CompositionLocalProvider(
        LocalDensity provides Density(density.density, minOf(density.fontScale, CAPTION_MAX_FONT_SCALE)),
    ) {
        CaptionText(caption, modifier)
    }
}

@Composable
private fun CaptionText(caption: String, modifier: Modifier) {
    val colors = LocalDemoColors.current
    val scroll = rememberScrollState()
    // how the text broke into lines, which says where whole lines start
    var lines by remember { mutableStateOf<TextLayoutResult?>(null) }
    // scrolled to its end, now and as the room it is given changes
    LaunchedEffect(caption, scroll.maxValue) { scroll.scrollTo(scroll.maxValue) }
    val split = lastSentenceStart(caption)
    Text(
        buildAnnotatedString {
            withStyle(SpanStyle(color = colors.muted)) { append(caption.substring(0, split)) }
            append(caption.substring(split))
        },
        modifier
            .testTag(VOICE_CAPTION_TAG)
            .layout { measurable, constraints ->
                // whole lines: the room it is given, less what would cut a line, so the scroll ends on a line's top
                val placeable =
                    measurable.measure(
                        constraints.copy(maxHeight = wholeLines(lines, caption, constraints.maxHeight)),
                    )
                layout(placeable.width, placeable.height) { placeable.place(0, 0) }
            }.fillMaxWidth()
            .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
            .drawWithContent {
                drawContent()
                // a DstIn mask: only its alpha counts, its colour is never seen. Once the text has scrolled, its first
                // line, whole, fades in from clear.
                val layout = lines
                if (scroll.value > 0 && layout != null) {
                    val first = layout.getLineForVerticalPosition(scroll.value.toFloat())
                    @Suppress("DemoRawColour")
                    drawRect(
                        Brush.verticalGradient(
                            listOf(Color.Transparent, Color.Black),
                            startY = 0f,
                            endY = layout.getLineBottom(first) - layout.getLineTop(first),
                        ),
                        blendMode = BlendMode.DstIn,
                    )
                }
            }.verticalScroll(scroll),
        color = colors.ink,
        style = DemoType.voiceCaption,
        textAlign = TextAlign.Center,
        onTextLayout = { lines = it },
    )
}

/**
 * The most of [room] that shows whole lines of [lines] (of [text]), the last lines of the text from a line's top to
 * its end; all of [room] when the lines aren't known yet or it is unbounded. Where it can, the first of them is one
 * that starts a sentence and leaves [SENTENCE_MIN_LINES] lines or more, so that what fades at the top is not the
 * tail of a sentence.
 */
private fun wholeLines(layout: TextLayoutResult?, text: String, room: Int): Int {
    // the lines are the last frame's: of another text (one that is no longer a start of this one), they say nothing
    val lines = layout?.takeIf { text.startsWith(it.layoutInput.text.text) }
    if (lines == null || room == Constraints.Infinity) return room
    val end = lines.size.height
    val first = (0 until lines.lineCount).firstOrNull { (end - lines.getLineTop(it)).toInt() <= room }
    if (first == null) {
        return minOf(room, (lines.getLineBottom(lines.lineCount - 1) - lines.getLineTop(lines.lineCount - 1)).toInt())
    }
    val starting =
        (first until lines.lineCount - SENTENCE_MIN_LINES + 1).firstOrNull {
            startsSentence(
                text,
                lines.getLineStart(it),
            )
        }
    return (end - lines.getLineTop(starting ?: first)).toInt()
}

/** The fewest lines of the reply that are worth snapping to a sentence's start for. */
private const val SENTENCE_MIN_LINES = 3

/** Whether a sentence starts at [offset] of [text]: its start, or what is before it ends one. */
private fun startsSentence(text: String, offset: Int): Boolean =
    offset == 0 ||
        (
            offset <= text.length &&
                (offset - 1 downTo 0).firstOrNull { !text[it].isWhitespace() }?.let { text[it] in SentenceEnds } == true
        )

/** The caption's test tag: its tests find the reply by where it is. */
internal const val VOICE_CAPTION_TAG = "voice_caption"

/** The reply's caption is the one text that fills the screen: it grows with the person's font only up to this. */
private const val CAPTION_MAX_FONT_SCALE = 1.5f

/** The state line's words (D191): where the conversation is, or, with the microphone off, why. */
internal fun line(resources: Resources, state: VoiceViewState): String =
    when (state.phase) {
        VoicePhase.Opening -> {
            resources.getString(R.string.ds_voice_opening)
        }

        VoicePhase.Listening -> {
            resources.getString(R.string.ds_voice_listening)
        }

        VoicePhase.Thinking -> {
            resources.getString(R.string.ds_voice_thinking)
        }

        VoicePhase.Speaking -> {
            resources.getString(R.string.ds_voice_speaking)
        }

        // idle with the microphone on is the moment between a tap on it and the ear opening
        VoicePhase.Idle -> {
            when {
                state.micOn -> {
                    resources.getString(R.string.ds_voice_opening)
                }

                state.mutedBy == MicOff.Quiet -> {
                    resources.getQuantityString(
                        R.plurals.ds_voice_muted_quiet,
                        state.quietMinutes,
                        state.quietMinutes,
                    )
                }

                state.mutedBy == MicOff.Noise -> {
                    resources.getString(R.string.ds_voice_muted_noise)
                }

                state.mutedBy == MicOff.Problem -> {
                    resources.getString(R.string.ds_voice_not_listening)
                }

                else -> {
                    resources.getString(R.string.ds_voice_muted)
                }
            }
        }
    }

/** The hint's words (D191): only what is true now, and what the person can do. */
@StringRes
internal fun hint(state: VoiceViewState): Int =
    when (state.phase) {
        VoicePhase.Opening, VoicePhase.Idle -> {
            if (state.micOn) R.string.ds_voice_hint_opening else R.string.ds_voice_hint_muted
        }

        VoicePhase.Listening -> {
            if (state.hearing) R.string.ds_voice_hint_hearing else R.string.ds_voice_hint_listen
        }

        VoicePhase.Thinking -> {
            R.string.ds_voice_hint_stop
        }

        VoicePhase.Speaking -> {
            if (state.micOn) R.string.ds_voice_hint_interrupt else R.string.ds_voice_hint_stop
        }
    }

/**
 * The logo as voice mode's one button besides close (D191): a tap stops the reply while the model thinks or speaks
 * ([onStop] set), and the logo goes still. At other times it is decoration, and a screen reader skips it. No ripple:
 * the logo is the brand mark, not a surface; the feedback is the reply stopping.
 */
@Composable
internal fun VoiceOrb(phase: VoicePhase, level: Float, onStop: (() -> Unit)?, modifier: Modifier = Modifier) {
    val stopLabel = stringResource(R.string.ds_voice_stop)
    val action =
        if (onStop != null) {
            Modifier
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    role = Role.Button,
                    onClick = onStop,
                ).semantics { contentDescription = stopLabel }
        } else {
            Modifier.clearAndSetSemantics {}
        }
    Box(modifier.testTag(VOICE_LOGO_TAG)) { VoiceLogo(phase, level, action) }
}

/**
 * The microphone toggle (D191), voice mode's one input control: an 80 dp circle, on with the accent fill and the mic in
 * the on-accent ink, muted with the tonal fill the system uses for what is off (as the composer's Think and plus) and
 * the slashed mic in the ink. While [hearing], a soft halo of the accent shows a turn has started. One switch to a
 * screen reader: "Microphone, On", its action Mute or Unmute.
 */
@Composable
internal fun MicToggle(on: Boolean, hearing: Boolean, onChange: (Boolean) -> Unit, modifier: Modifier = Modifier) {
    val colors = LocalDemoColors.current
    val instant = animationsDisabled()

    @Untranslated("an animation's label, for Android Studio's tools")
    val fill by animateColorAsState(
        if (on) colors.accent else colors.hairline,
        if (instant) snap() else tween(DemoMotion.STANDARD_MILLIS, easing = DemoMotion.standard),
        label = "mic fill",
    )

    @Untranslated("an animation's label, for Android Studio's tools")
    val halo by animateFloatAsState(
        if (hearing) HALO_ALPHA else 0f,
        if (instant) snap() else tween(DemoMotion.STANDARD_MILLIS, easing = DemoMotion.standard),
        label = "mic halo",
    )
    val name = stringResource(R.string.ds_voice_mic)
    val state = stringResource(if (on) R.string.ds_voice_on else R.string.ds_voice_off)
    val action = stringResource(if (on) R.string.ds_voice_mute else R.string.ds_voice_unmute)
    Box(
        modifier
            .padding(HALO_WIDTH)
            .size(DemoSize.talkButton)
            .drawBehind {
                if (halo > 0f) {
                    drawCircle(colors.accent.copy(alpha = halo), radius = size.minDimension / 2 + HALO_WIDTH.toPx())
                }
            }.clip(CircleShape)
            .background(fill)
            .toggleable(value = on, role = Role.Switch, onValueChange = onChange)
            .semantics {
                contentDescription = name
                stateDescription = state
                onClick(label = action) {
                    onChange(!on)
                    true
                }
            },
        contentAlignment = Alignment.Center,
    ) {
        Crossfade(
            on,
            animationSpec = if (instant) snap() else tween(DemoMotion.SWAP_MILLIS),
            label = MIC_GLYPH,
        ) { isOn ->
            Icon(
                if (isOn) DemoIcons.Mic else DemoIcons.MicOff,
                contentDescription = null,
                tint = if (isOn) colors.onAccent else colors.ink,
                modifier = Modifier.size(DemoSize.talkGlyph),
            )
        }
    }
}

/** Where the caption's last sentence starts: after the last sentence end that has text after it, else 0. */
internal fun lastSentenceStart(text: String): Int {
    val trimmed = text.trimEnd()
    var i = trimmed.length - 1
    while (i > 0) {
        if (trimmed[i - 1] in SentenceEnds && trimmed[i].isWhitespace()) return i + 1
        i--
    }
    return 0
}

private val SentenceEnds = setOf('.', '!', '?', '…')

/** The mic toggle's halo over the canvas while a turn is being heard: how strong it is, and how far it reaches. */
private const val HALO_ALPHA = 0.10f
private val HALO_WIDTH = DemoSpacing.item

/**
 * [VoiceView] over the whole window, as voice mode opens over the chat (D100): back closes it. The window has no dim
 * of its own, its system bars draw over the view's canvas, and their icons follow the theme.
 */
@Composable
fun VoiceDialog(
    state: VoiceViewState,
    actions: VoiceViewActions,
    modifier: Modifier = Modifier,
    notice: (@Composable () -> Unit)? = null,
) {
    val dark = LocalDemoColors.current.isDark
    FullScreenDialog(onDismissRequest = actions.onClose, lightBars = !dark) {
        VoiceView(state, actions, modifier, notice)
    }
}

@Untranslated("an animation's label, for Android Studio's tools")
private const val MIC_GLYPH = "mic glyph"
