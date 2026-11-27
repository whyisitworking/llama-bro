package com.suhel.llamabro.demo.designsystem.components

import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.style.TextOverflow
import com.suhel.llamabro.demo.designsystem.effects.glass.LocalBackdrop
import com.suhel.llamabro.demo.designsystem.effects.glass.LocalGlassChips
import com.suhel.llamabro.demo.designsystem.effects.glass.chipGlass
import com.suhel.llamabro.demo.designsystem.effects.glass.glass
import com.suhel.llamabro.demo.designsystem.effects.glass.glassClickable
import com.suhel.llamabro.demo.designsystem.foundation.DemoShapes
import com.suhel.llamabro.demo.designsystem.foundation.DemoSize
import com.suhel.llamabro.demo.designsystem.foundation.DemoSpacing
import com.suhel.llamabro.demo.designsystem.foundation.DemoType
import com.suhel.llamabro.demo.designsystem.foundation.LocalDemoColors
import com.suhel.llamabro.demo.designsystem.foundation.LocalGlass
import com.suhel.llamabro.demo.designsystem.layout.isLargeText
import com.suhel.llamabro.demo.designsystem.layout.vertical

/**
 * The title of a [TopBar]: [title] ("Qwen3.5 0.8B", "Portfolio bio") with an optional [subtitle] ("On this phone",
 * "Gemma 3 4B"). [chevron] adds the ⌄ that says it opens something (the model switcher); [onClick] makes it tappable.
 */
@Composable
fun TopBarTitle(
    title: String,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    chevron: Boolean = false,
    onClick: (() -> Unit)? = null,
    /** The Models page's title (D123): light and a step larger, naming the page without weight. */
    light: Boolean = false,
    /** How many lines the title may wrap to before it is cut: 2 for a model's name, which must be read whole (D150). */
    lines: Int = 1,
    /**
     * Small (D159): the title in [DemoType.titleSmall] and the subtitle, dimmer, in [DemoType.bodySmall], each on one
     * line, the subtitle on two at a large font, so a model's name under a chat's is still read whole.
     */
    compact: Boolean = false,
) {
    val colors = LocalDemoColors.current
    // on a floating bar a title that opens something is a raised pill of its own (D148); a page's name is just text
    val backdrop = LocalBackdrop.current.takeIf { onClick != null && LocalGlassChips.current }
    val chip = backdrop != null
    val presses = if (chip) remember { MutableInteractionSource() } else null
    Column(
        modifier
            .chipGlass(backdrop, LocalGlass.current.chip, presses)
            .clip(if (chip) CircleShape else DemoShapes.card)
            .then(if (onClick != null) Modifier.glassClickable(presses, glass = chip, onClick = onClick) else Modifier)
            .heightIn(min = DemoSize.target)
            .padding(vertical = DemoSpacing.inline)
            .then(if (chip) Modifier.padding(horizontal = DemoSpacing.item) else Modifier),
        verticalArrangement = Arrangement.Center,
    ) {
        val chevronOnTitle = chevron && subtitle == null
        Row(verticalAlignment = Alignment.CenterVertically) {
            // a model's name wraps rather than lose its end (always where [lines] allows, at large font anywhere): the
            // name is never what gets cut first
            Text(
                title,
                Modifier.weight(1f, fill = false),
                color = colors.ink,
                style =
                    when {
                        compact -> DemoType.titleSmall
                        light -> DemoType.screenTitleLight
                        else -> DemoType.screenTitle
                    },
                maxLines = maxOf(lines, if (isLargeText()) 2 else 1),
                overflow = TextOverflow.Ellipsis,
            )
            if (chevronOnTitle) {
                Icon(
                    DemoIcons.ChevronDown,
                    contentDescription = null,
                    tint = colors.ink,
                    modifier = Modifier.size(DemoSize.iconSmall),
                )
            }
        }
        if (subtitle != null) TopBarSubtitle(subtitle, chevron, compact)
    }
}

/** A [TopBarTitle]'s second line, dimmer, with the chevron after it when it has one; [compact] as there (D159). */
@Composable
private fun TopBarSubtitle(subtitle: String, chevron: Boolean, compact: Boolean) {
    val colors = LocalDemoColors.current
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(
            subtitle,
            Modifier.weight(1f, fill = false),
            color = colors.muted,
            style = if (compact) DemoType.bodySmall else DemoType.bodyMedium,
            maxLines = if (compact && isLargeText()) 2 else 1,
            overflow = TextOverflow.Ellipsis,
        )
        if (chevron) {
            Icon(
                DemoIcons.ChevronDown,
                contentDescription = null,
                tint = colors.muted,
                modifier = Modifier.size(DemoSize.iconSmall),
            )
        }
    }
}
