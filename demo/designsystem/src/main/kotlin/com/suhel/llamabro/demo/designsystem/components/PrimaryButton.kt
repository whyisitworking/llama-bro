package com.suhel.llamabro.demo.designsystem.components

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import com.suhel.llamabro.demo.designsystem.foundation.DemoSize
import com.suhel.llamabro.demo.designsystem.foundation.DemoSpacing
import com.suhel.llamabro.demo.designsystem.foundation.DemoType
import com.suhel.llamabro.demo.designsystem.foundation.LocalDemoColors
import com.suhel.llamabro.demo.designsystem.layout.vertical

/** What a [PrimaryButton] fills with: [Accent] the ink primary, [Danger] the danger ink, for an action that deletes. */
enum class PrimaryButtonStyle { Accent, Danger }

/**
 * The one strong button of a screen or sheet ("Get Qwen3.5 0.8B", "Save", "New chat"): the ink primary, [onAccent]
 * text, a [DemoSize.button] pill, the height of every button. A [PrimaryButtonStyle.Danger] button is the same pill
 * filled with the danger ink ("Remove"), its text still [onAccent]: 5.97:1 in light and 8.05:1 in dark (the tokens'
 * own pair, asserted in `TokensTest`). Disabled, either is a flat hairline pill
 * with muted text, which still reads as a label (a faded ink pill would put its label on grey). [maxLines] 1 keeps a
 * long label ("Get UD-Q4_K_XL · 3.4 GB · about 8 min") to the button's height, ellipsised.
 */
@Composable
fun PrimaryButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    maxLines: Int = Int.MAX_VALUE,
    style: PrimaryButtonStyle = PrimaryButtonStyle.Accent,
) {
    val colors = LocalDemoColors.current
    val fill = if (style == PrimaryButtonStyle.Danger) colors.danger else colors.accent
    Box(
        modifier
            .heightIn(min = DemoSize.button)
            .clip(CircleShape)
            .background(if (enabled) fill else colors.hairline)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .padding(horizontal = DemoSpacing.section, vertical = DemoSpacing.block),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text,
            color = if (enabled) colors.onAccent else colors.muted,
            style = DemoType.title,
            textAlign = TextAlign.Center,
            maxLines = maxLines,
            overflow = TextOverflow.Ellipsis,
        )
    }
}
