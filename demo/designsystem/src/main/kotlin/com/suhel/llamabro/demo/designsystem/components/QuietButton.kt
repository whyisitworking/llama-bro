package com.suhel.llamabro.demo.designsystem.components

import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import com.suhel.llamabro.demo.designsystem.foundation.DemoAlpha
import com.suhel.llamabro.demo.designsystem.foundation.DemoShapes
import com.suhel.llamabro.demo.designsystem.foundation.DemoSize
import com.suhel.llamabro.demo.designsystem.foundation.DemoSpacing
import com.suhel.llamabro.demo.designsystem.foundation.DemoType
import com.suhel.llamabro.demo.designsystem.foundation.LocalDemoColors

/** A [QuietButton]'s look: [Link] underlined text, [Danger] the same in the danger ink, [Outlined] a hairline pill. */
enum class QuietButtonStyle { Link, Outlined, Danger }

/**
 * Where a link's words are in a target wider than they are: [Center], alone or stacked under a wide button; [End],
 * closing a row, so the words end on its text edge; or [Start], under text that the words line up with. Words that wrap
 * are centred over each other, but each line starts at the start with [Start].
 */
enum class QuietButtonAlign(internal val content: Alignment) {
    Start(Alignment.CenterStart),
    Center(Alignment.Center),
    End(Alignment.CenterEnd),
}

/**
 * A quiet text action in the ink ("Unload", "Reset to the model's defaults"). With no hue to tell it from body text
 * (D69) the [QuietButtonStyle.Link] is underlined, and so is [QuietButtonStyle.Danger], for what removes something
 * ("Remove"); [QuietButtonStyle.Outlined] gives it a small hairline outline (D184, D223). Whatever the style it is
 * [DemoSize.button] tall, the primary's height, and a label too long for its width ellipsises rather than clipping,
 * unless it may wrap ([maxLines]: a dialog's buttons at large font, whose labels are never cut). [align] places a
 * link's words; an outlined pill's are always centred.
 */
@Composable
fun QuietButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    style: QuietButtonStyle = QuietButtonStyle.Link,
    enabled: Boolean = true,
    maxLines: Int = 1,
    align: QuietButtonAlign = QuietButtonAlign.Center,
) {
    val colors = LocalDemoColors.current
    val outlined = style == QuietButtonStyle.Outlined
    val placed = if (outlined) QuietButtonAlign.Center else align
    // an outlined button is Material's outlined button, a full pill; a link is text on a small corner
    val shape = if (outlined) CircleShape else DemoShapes.chip
    val ink = if (style == QuietButtonStyle.Danger) colors.danger else colors.accent
    Box(
        modifier
            // the 48 dp target is the box itself, so that a short label can be at the box's start or end
            .defaultMinSize(minWidth = DemoSize.target, minHeight = DemoSize.target)
            .alpha(if (enabled) 1f else DemoAlpha.DISABLED)
            .clip(shape)
            .then(
                if (outlined) {
                    Modifier.border(DemoSize.hairline, colors.muted, shape)
                } else {
                    Modifier
                },
            ).clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .heightIn(min = DemoSize.button)
            .padding(horizontal = if (outlined) DemoSpacing.item else DemoSpacing.block, vertical = DemoSpacing.block),
        contentAlignment = placed.content,
    ) {
        Text(
            text,
            color = ink,
            // a link is only words, so the underline says that it acts
            style = if (outlined) DemoType.label else DemoType.label.underlined(),
            textAlign = if (placed == QuietButtonAlign.Start) TextAlign.Start else TextAlign.Center,
            maxLines = maxLines,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

private fun TextStyle.underlined(): TextStyle = copy(textDecoration = TextDecoration.Underline)
