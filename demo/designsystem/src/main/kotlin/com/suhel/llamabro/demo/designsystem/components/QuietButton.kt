package com.suhel.llamabro.demo.designsystem.components

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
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

/** A [QuietButton]'s look: [Link] underlined text, or [Danger], the same in the danger ink. */
enum class QuietButtonStyle { Link, Danger }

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
 * ("Remove"). Whatever the style it is
 * [DemoSize.button] tall, the primary's height, and a label too long for its width ellipsises rather than clipping,
 * unless it may wrap ([maxLines]: a dialog's buttons at large font, whose labels are never cut). [align] places its
 * words.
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
    val ink = if (style == QuietButtonStyle.Danger) colors.danger else colors.accent
    Box(
        modifier
            // the 48 dp target is the box itself, so that a short label can be at the box's start or end
            .defaultMinSize(minWidth = DemoSize.target, minHeight = DemoSize.target)
            .alpha(if (enabled) 1f else DemoAlpha.DISABLED)
            .clip(DemoShapes.chip)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .heightIn(min = DemoSize.button)
            .padding(horizontal = DemoSpacing.block, vertical = DemoSpacing.block),
        contentAlignment = align.content,
    ) {
        Text(
            text,
            color = ink,
            // a link is only words, so the underline says that it acts
            style = DemoType.label.underlined(),
            textAlign = if (align == QuietButtonAlign.Start) TextAlign.Start else TextAlign.Center,
            maxLines = maxLines,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

private fun TextStyle.underlined(): TextStyle = copy(textDecoration = TextDecoration.Underline)

/**
 * A link on a line of its own under text: its words start where the text of the rows and notes over it does, so no
 * screen places one by hand (docs/design/design-system.md, rule 13). Not [inset], under a page's own words, they start
 * on the gutter, where those do.
 */
@Composable
fun LinkUnder(action: TextAction, modifier: Modifier = Modifier, inset: Boolean = true, enabled: Boolean = true) {
    QuietButton(
        action.label,
        action.onClick,
        // with its own padding, the words are on the text's edge
        if (inset) {
            modifier.padding(start = DemoSpacing.item - DemoSpacing.block)
        } else {
            modifier.offset(x = -DemoSpacing.block)
        },
        enabled = enabled,
        maxLines = LINK_LINES,
        align = QuietButtonAlign.Start,
    )
}

private const val LINK_LINES = 2
