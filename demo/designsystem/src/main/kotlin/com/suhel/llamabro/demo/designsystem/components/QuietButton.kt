package com.suhel.llamabro.demo.designsystem.components

import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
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
import com.suhel.llamabro.demo.designsystem.layout.vertical
import com.suhel.llamabro.demo.designsystem.patterns.models.ink

/**
 * A quiet text action in the ink ("Unload", "Reset to the model's defaults"). With no hue to tell it from body text
 * (D69) it is underlined, unless it is [bordered], which gives it the small hairline outline of the download controls,
 * or destructive, which has its own colour. Bordered or not it is [DemoSize.button] tall, the primary's height, and a
 * label too long for its width ellipsises rather than clipping, unless it may wrap ([maxLines]: a
 * dialog's buttons at large font, whose labels are never cut). [subtle] is the model card's quiet secondary (D123): its
 * label at the primary's size and weight (N4), bordered by the faintest line, the hairline (the label says it acts).
 */
@Composable
fun QuietButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    bordered: Boolean = false,
    destructive: Boolean = false,
    maxLines: Int = 1,
    subtle: Boolean = false,
) {
    val colors = LocalDemoColors.current
    // a bordered button is Material's outlined button, a full pill; a quiet one is text on a small corner
    val shape = if (bordered) CircleShape else DemoShapes.chip
    val ink = if (destructive) colors.danger else colors.accent
    Box(
        modifier
            .minimumInteractiveComponentSize()
            .alpha(if (enabled) 1f else DemoAlpha.DISABLED)
            .clip(shape)
            .then(
                if (bordered) {
                    Modifier.border(
                        DemoSize.hairline,
                        when {
                            destructive -> colors.danger
                            subtle -> colors.hairline
                            else -> colors.muted
                        },
                        shape,
                    )
                } else {
                    Modifier
                },
            ).clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .heightIn(min = DemoSize.button)
            .padding(horizontal = if (bordered) DemoSpacing.item else DemoSpacing.block, vertical = DemoSpacing.block),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text,
            color = ink,
            // unbordered, the ink-coloured label has no hue to say it acts, so it is underlined, like a link
            style =
                when {
                    subtle -> DemoType.title
                    bordered || destructive -> DemoType.label
                    else -> DemoType.label.underlined()
                },
            textAlign = TextAlign.Center,
            maxLines = maxLines,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

private fun TextStyle.underlined(): TextStyle = copy(textDecoration = TextDecoration.Underline)
