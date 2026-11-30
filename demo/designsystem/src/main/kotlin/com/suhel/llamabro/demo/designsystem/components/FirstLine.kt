package com.suhel.llamabro.demo.designsystem.components

import androidx.compose.foundation.layout.padding
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import com.suhel.llamabro.demo.designsystem.foundation.DemoSpacing

/** Up to this many lines of text, a row's glyph and control centre on them (D218). */
internal const val CENTRED_LINES = 2

/** Whether a row's [lines] of text run past what its glyph and control centre on. */
internal fun isTall(lines: Int): Boolean = lines > CENTRED_LINES

/** How a row lines its slots up: centred, or at the top once the text is [tall]. */
internal fun rowAlignment(tall: Boolean): Alignment.Vertical = if (tall) Alignment.Top else Alignment.CenterVertically

/**
 * What a [tall] row's words and glyph start below its top, so the first line's centre is where a 48 dp control's
 * centre is when the control sits flush at the top: a line of text is 24 dp tall, a control a target.
 */
internal fun Modifier.firstLineInset(tall: Boolean): Modifier = if (tall) padding(top = DemoSpacing.compact) else this
