package com.suhel.llamabro.demo.designsystem.components

import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.layout
import com.suhel.llamabro.demo.designsystem.foundation.DemoSpacing

/** Up to this many lines of text, a row's glyph and control centre on them (D218). */
internal const val CENTRED_LINES = 2

/** Whether a row's [lines] of text run past what its glyph and control centre on. */
internal fun isTall(lines: Int): Boolean = lines > CENTRED_LINES

/** How a row lines its slots up: centred, or at the top once the text is [tall]. */
internal fun rowAlignment(tall: Boolean): Alignment.Vertical = if (tall) Alignment.Top else Alignment.CenterVertically

/**
 * Where a [tall] row's first line is centred, from the top of its words: half a line of text (24 dp), 12 dp. The glyph,
 * which is a line tall, sits on it with no help; a control, which is taller, is lifted onto it ([onFirstLine]).
 */
internal val FirstLineCentre = DemoSpacing.compact

/**
 * A [tall] row has [DemoSpacing.compact] above and below its words, equal on both sides, so that a 48 dp control
 * lifted onto the first line still starts inside the row; otherwise the row's usual [DemoSpacing.block].
 */
internal fun rowPadding(tall: Boolean) = if (tall) DemoSpacing.compact else DemoSpacing.block

/**
 * Puts the centre of a control on the first line of a [tall] row's words, whatever its height (a 48 dp target, a 32 dp
 * switch): the control hangs from the top of the words by the difference.
 */
internal fun Modifier.onFirstLine(tall: Boolean): Modifier =
    if (!tall) {
        this
    } else {
        layout { measurable, constraints ->
            val placeable = measurable.measure(constraints)
            layout(placeable.width, placeable.height) {
                placeable.placeRelative(
                    0,
                    FirstLineCentre.roundToPx() - placeable.height / 2,
                )
            }
        }
    }

/**
 * A row whose second text changes as the person watches (a download, a document being added) has this many lines of
 * room for it from the start, and its controls at the top whatever its lines, so that nothing moves as the text goes
 * from one line to two.
 */
internal const val CHANGING_LINES = 2
