package com.suhel.llamabro.demo.designsystem.patterns.chat

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onLongClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import com.suhel.llamabro.demo.designsystem.R
import com.suhel.llamabro.demo.designsystem.effects.softShadow
import com.suhel.llamabro.demo.designsystem.foundation.DemoShapes
import com.suhel.llamabro.demo.designsystem.foundation.DemoSize
import com.suhel.llamabro.demo.designsystem.foundation.DemoSpacing
import com.suhel.llamabro.demo.designsystem.foundation.DemoType
import com.suhel.llamabro.demo.designsystem.foundation.LocalDemoColors
import com.suhel.llamabro.demo.designsystem.layout.vertical

/**
 * Long-press for a message's actions (copy, edit, share, regenerate), with a haptic tick; a plain tap does nothing. It
 * is not a click: a clickable bubble whose text has scrolled out of view reads to a screen reader as a button with no
 * label, and its double tap would do nothing. A screen reader offers the actions by name instead. The touch area is at
 * least 48 dp even when a short reply is not; the drawn size doesn't change.
 */
private fun Modifier.messageActions(onLongClick: (() -> Unit)?, touchArea: Boolean): Modifier =
    if (onLongClick == null) {
        // a reply still being written has no actions yet but keeps the saved reply's size (D146)
        if (touchArea) minimumInteractiveComponentSize() else this
    } else {
        composed {
            val label = stringResource(R.string.ds_message_actions)
            val haptics = LocalHapticFeedback.current
            val action by rememberUpdatedState(onLongClick)
            // the action and the touch go before the minimum size, so both cover the 48 dp it makes, not only the
            // bubble inside it
            Modifier
                .semantics {
                    onLongClick(label) {
                        action()
                        true
                    }
                }.pointerInput(haptics) {
                    detectTapGestures(
                        onLongPress = {
                            haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                            action()
                        },
                    )
                }.minimumInteractiveComponentSize()
        }
    }

/**
 * The user's message: a soft neutral bubble (the theme's `bubble` colour) on the right with ink text, its tail corner
 * bottom end, at most 80% of the row; attached [images] above it, each opening with [onImageClick] (its index) when
 * given; the [time] in its corner (the chat list layout only). A voice message (D76) is its [voice] clip in a bubble of
 * the same shape, played and paused with [onVoiceToggle], the time at the end of its length's line, with its [caption]
 * under it in muted [DemoType.bodyMedium] when voice mode captioned it (D100).
 */
@Composable
fun UserBubble(
    text: String,
    modifier: Modifier = Modifier,
    time: String? = null,
    images: List<ImageBitmap> = emptyList(),
    onLongClick: (() -> Unit)? = null,
    onImageClick: ((index: Int) -> Unit)? = null,
    voice: VoiceClip? = null,
    onVoiceToggle: () -> Unit = {},
    caption: String? = null,
    document: DocumentLabel? = null,
) {
    val colors = LocalDemoColors.current
    Column(
        modifier.fillMaxWidth(),
        horizontalAlignment = Alignment.End,
        verticalArrangement = Arrangement.spacedBy(DemoSpacing.inline),
    ) {
        val openLabel = stringResource(R.string.ds_open_photo)
        images.forEachIndexed { index, image ->
            Image(
                image,
                contentDescription = stringResource(R.string.ds_photo_position, index + 1, images.size),
                modifier =
                    Modifier
                        .size(
                            width = DemoSize.messageImageWidth,
                            height = DemoSize.messageImageHeight,
                        ).clip(DemoShapes.card)
                        .then(
                            if (onImageClick == null) {
                                Modifier
                            } else {
                                Modifier.clickable(onClickLabel = openLabel, role = Role.Image) { onImageClick(index) }
                            },
                        ),
                contentScale = ContentScale.Crop,
            )
        }
        if (document != null) {
            DocumentChip(document, Modifier.bubbleIn(end = true).messageActions(onLongClick, false))
        }
        if (voice != null) {
            VoiceBubble(
                voice,
                onVoiceToggle,
                Modifier
                    .bubbleIn(end = true)
                    .clip(DemoShapes.userBubble)
                    .background(colors.bubble)
                    .messageActions(onLongClick, false),
                time = time.takeIf { text.isEmpty() },
            )
            if (!caption.isNullOrEmpty()) {
                Text(
                    caption,
                    Modifier.bubbleIn(end = true).padding(horizontal = DemoSpacing.inline),
                    color = colors.muted,
                    style = DemoType.bodyMedium,
                    textAlign = TextAlign.End,
                )
            }
        }
        if (text.isNotEmpty() || (time != null && voice == null)) {
            Column(
                Modifier
                    .bubbleIn(end = true)
                    .clip(DemoShapes.userBubble)
                    .background(colors.bubble)
                    .messageActions(onLongClick, false)
                    .padding(horizontal = DemoSpacing.item, vertical = DemoSpacing.compact),
                horizontalAlignment = Alignment.End,
                verticalArrangement = Arrangement.spacedBy(DemoSpacing.inline),
            ) {
                if (text.isNotEmpty()) Text(text, color = colors.ink, style = DemoType.body)
                if (time != null) Text(time, color = colors.muted, style = DemoType.bodySmall)
            }
        }
    }
}

/**
 * A reply in the chat list layout: a raised surface bubble on the left, its tail corner bottom start, at most 80%
 * of the row, with the [time] (and " · [speed]") at its start, as the user's is at its end.
 */
@Composable
fun ModelBubble(
    content: @Composable () -> Unit,
    modifier: Modifier = Modifier,
    time: String? = null,
    speed: String? = null,
    onLongClick: (() -> Unit)? = null,
    /** Lays the reply out as one with actions even without them, so it keeps its size when they arrive (D146). */
    touchArea: Boolean = onLongClick != null,
) {
    val colors = LocalDemoColors.current
    Box(modifier.fillMaxWidth()) {
        Column(
            Modifier
                .bubbleIn(end = false)
                .softShadow(DemoShapes.modelBubble, colors)
                .clip(DemoShapes.modelBubble)
                .background(colors.surface)
                .messageActions(onLongClick, touchArea)
                .padding(horizontal = DemoSpacing.item, vertical = DemoSpacing.compact),
            verticalArrangement = Arrangement.spacedBy(DemoSpacing.inline),
        ) {
            content()
            if (time != null || speed != null) {
                // a no-break space before the dot, as the app's lines have: a wrapped line never starts with it
                Text(
                    listOfNotNull(time, speed).joinToString("\u00A0· "),
                    color = colors.muted,
                    style = DemoType.bodySmall,
                )
            }
        }
    }
}

/** A reply in the sidebar layout: written on the page, full width, with the [speed] line ("38 words/s") under it. */
@Composable
fun OpenReply(
    content: @Composable () -> Unit,
    modifier: Modifier = Modifier,
    speed: String? = null,
    onLongClick: (() -> Unit)? = null,
    /** Lays the reply out as one with actions even without them, so it keeps its size when they arrive (D146). */
    touchArea: Boolean = onLongClick != null,
) {
    val colors = LocalDemoColors.current
    Column(
        modifier.fillMaxWidth().messageActions(onLongClick, touchArea),
        verticalArrangement = Arrangement.spacedBy(DemoSpacing.inline),
    ) {
        content()
        if (speed != null) Text(speed, color = colors.muted, style = DemoType.bodySmall)
    }
}

/** Lays a bubble out at most [fraction] of the row wide, against the end ([end]) or the start of the row. */
internal fun Modifier.bubbleIn(end: Boolean, fraction: Float = 0.8f): Modifier =
    layout { measurable, constraints ->
        val placeable =
            measurable.measure(
                constraints.copy(minWidth = 0, maxWidth = (constraints.maxWidth * fraction).toInt()),
            )
        val width = if (constraints.hasBoundedWidth) constraints.maxWidth else placeable.width
        layout(width, placeable.height) { placeable.placeRelative(if (end) width - placeable.width else 0, 0) }
    }
