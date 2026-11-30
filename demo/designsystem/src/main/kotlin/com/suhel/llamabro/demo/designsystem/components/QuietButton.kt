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

/** How a [QuietButton] looks: [Link] underlined text, [Outlined] a muted hairline pill, [Danger] a danger-ink pill. */
enum class QuietButtonStyle { Link, Outlined, Danger }

/**
 * A quiet text action in the ink ("Unload", "Reset to the model's defaults"). With no hue to tell it from body text
 * (D69) the [QuietButtonStyle.Link] is underlined; [QuietButtonStyle.Outlined] gives it the small hairline outline of
 * the download controls, and [QuietButtonStyle.Danger] its own colour (D184). Whatever the style it is
 * [DemoSize.button] tall, the primary's height, and a label too long for its width ellipsises rather than clipping,
 * unless it may wrap ([maxLines]: a dialog's buttons at large font, whose labels are never cut).
 */
@Composable
fun QuietButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    style: QuietButtonStyle = QuietButtonStyle.Link,
    enabled: Boolean = true,
    maxLines: Int = 1,
) {
    val colors = LocalDemoColors.current
    val outlined = style != QuietButtonStyle.Link
    // an outlined button is Material's outlined button, a full pill; a link is text on a small corner
    val shape = if (outlined) CircleShape else DemoShapes.chip
    val ink = if (style == QuietButtonStyle.Danger) colors.danger else colors.accent
    Box(
        modifier
            // the 48 dp target is the box itself, so that a short label can end at the box's end
            .defaultMinSize(minWidth = DemoSize.target, minHeight = DemoSize.target)
            .alpha(if (enabled) 1f else DemoAlpha.DISABLED)
            .clip(shape)
            .then(
                if (outlined) {
                    Modifier.border(
                        DemoSize.hairline,
                        if (style == QuietButtonStyle.Danger) colors.danger else colors.muted,
                        shape,
                    )
                } else {
                    Modifier
                },
            ).clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .heightIn(min = DemoSize.button)
            .padding(horizontal = if (outlined) DemoSpacing.item else DemoSpacing.block, vertical = DemoSpacing.block),
        // a link that is shorter than its 48 dp target ends its label at the target's end, where a row's text edge is
        contentAlignment = if (outlined) Alignment.Center else Alignment.CenterEnd,
    ) {
        Text(
            text,
            color = ink,
            // a link's ink-coloured label has no hue to say it acts, so it is underlined
            style = if (outlined) DemoType.label else DemoType.label.underlined(),
            textAlign = TextAlign.Center,
            maxLines = maxLines,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

private fun TextStyle.underlined(): TextStyle = copy(textDecoration = TextDecoration.Underline)
