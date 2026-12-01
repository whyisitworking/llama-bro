package com.suhel.llamabro.demo.designsystem.components

import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextOverflow
import com.suhel.llamabro.demo.designsystem.effects.glass.LocalBackdrop
import com.suhel.llamabro.demo.designsystem.effects.glass.LocalGlassChips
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
 * How big a [TopBarTitle] is: a [Page]'s name in [DemoType.screenTitle], a [Compact] chat title (D159), or a [Small]
 * name alone, as big as a compact title's second line, where a large font leaves it little room (D224).
 */
enum class TopBarTitleSize(internal val title: TextStyle, internal val subtitle: TextStyle) {
    Page(DemoType.screenTitle, DemoType.bodyMedium),
    Compact(DemoType.label, DemoType.bodySmall),
    Small(DemoType.bodySmall, DemoType.bodySmall),
}

/**
 * The title of a [TopBar]: [title] ("Qwen3.5 0.8B", "Portfolio bio") with an optional [subtitle] ("On this phone",
 * "Gemma 3 4B"). [onClick] makes it tappable and shows the ⌄ that says it opens something (the model switcher): such a
 * title fills the space its bar gives it, its text at the start and the ⌄ at the end, whatever the name's length
 * (D187), inside a pill: glass on a floating bar, a tonal fill elsewhere. A plain page title is just its text.
 */
@Composable
fun TopBarTitle(
    title: String,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    onClick: (() -> Unit)? = null,
    /** How many lines the title may wrap to before it is cut: 2 for a model's name, which must be read whole (D150). */
    lines: Int = 1,
    /**
     * [TopBarTitleSize.Compact] (D159): the title in [DemoType.label] and the subtitle, dimmer, in
     * [DemoType.bodySmall]. In either size the subtitle is on one line, and on two at a large font, so a model's name
     * under a chat's is still read whole.
     */
    size: TopBarTitleSize = TopBarTitleSize.Page,
    /**
     * What goes with the line the ⌄ is on, the model's name (its download's ring): beside the name while both fit, else
     * on a line of its own under it, so the name is never cut to make room.
     */
    trailing: (@Composable () -> Unit)? = null,
) {
    val colors = LocalDemoColors.current
    // on a floating bar a title that opens something is a raised pill of its own (D148); a page's name is just text
    val backdrop = LocalBackdrop.current.takeIf { onClick != null && LocalGlassChips.current }
    val chip = backdrop != null
    val chevron = onClick != null
    // a title that opens something is a pill either way: on glass the raised chip, off it (the light tier, the fill
    // fallback) the tonal fill, so the ⌄ sits inside a container with the name and never floats at the bar's end
    val pill = onClick != null
    val presses = if (chip) remember { MutableInteractionSource() } else null
    Column(
        modifier
            .then(if (onClick != null) Modifier.fillMaxWidth() else Modifier)
            .then(
                if (backdrop != null) {
                    Modifier.glass(backdrop, LocalGlass.current.chip, DemoShapes.radiusExtraLarge, presses)
                } else {
                    Modifier
                },
            )
            // a pill while its words are short; its corners stop growing with it, or they would cut into taller ones
            .clip(if (pill) DemoShapes.composer else DemoShapes.card)
            .then(if (pill && !chip) Modifier.background(colors.accentSoft) else Modifier)
            .then(if (onClick != null) Modifier.glassClickable(presses, glass = chip, onClick = onClick) else Modifier)
            .heightIn(min = DemoSize.target)
            .padding(vertical = DemoSpacing.inline)
            .then(if (pill) Modifier.padding(horizontal = DemoSpacing.item) else Modifier),
        verticalArrangement = Arrangement.Center,
    ) {
        TopBarTitleLine(
            title,
            chevron,
            chevronOnTitle = chevron && subtitle == null,
            lines,
            size,
            trailing.takeIf { subtitle == null },
        )
        if (subtitle != null) TopBarSubtitle(subtitle, chevron, size, trailing)
    }
}

/**
 * A [TopBarTitle]'s first line: the [title], filling the line when it is [tappable], with the ⌄ after it when
 * [chevronOnTitle] (no subtitle to carry it); [lines], [size] and [trailing] as there.
 */
@Composable
private fun TopBarTitleLine(
    title: String,
    tappable: Boolean,
    chevronOnTitle: Boolean,
    lines: Int,
    size: TopBarTitleSize,
    trailing: (@Composable () -> Unit)?,
) {
    val colors = LocalDemoColors.current
    Row(if (tappable) Modifier.fillMaxWidth() else Modifier, verticalAlignment = Alignment.CenterVertically) {
        // a model's name wraps rather than lose its end (always where [lines] allows, at large font anywhere): the
        // name is never what gets cut first
        WithTrailing(Modifier.weight(1f, fill = tappable), trailing) {
            Text(
                title,
                color = colors.ink,
                style = size.title,
                maxLines = maxOf(lines, if (isLargeText()) 2 else 1),
                overflow = TextOverflow.Ellipsis,
            )
        }
        if (chevronOnTitle) {
            Icon(
                DemoIcons.ChevronDown,
                contentDescription = null,
                tint = colors.ink,
                modifier = Modifier.size(DemoSize.iconSmall),
            )
        }
    }
}

/** A [TopBarTitle]'s dimmer second line, then its [chevron] if it has one; [size] and [trailing] as there. */
@Composable
private fun TopBarSubtitle(
    subtitle: String,
    chevron: Boolean,
    size: TopBarTitleSize,
    trailing: (@Composable () -> Unit)?,
) {
    val colors = LocalDemoColors.current
    Row(if (chevron) Modifier.fillMaxWidth() else Modifier, verticalAlignment = Alignment.CenterVertically) {
        WithTrailing(Modifier.weight(1f, fill = chevron), trailing) {
            Text(
                subtitle,
                color = colors.muted,
                style = size.subtitle,
                maxLines = if (isLargeText()) 2 else 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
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

/** A line's [words], then [trailing] beside them, or under them when the two don't fit on one line. */
@Composable
private fun WithTrailing(modifier: Modifier, trailing: (@Composable () -> Unit)?, words: @Composable () -> Unit) {
    FlowRow(
        modifier,
        horizontalArrangement = Arrangement.spacedBy(DemoSpacing.block),
        itemVerticalAlignment = Alignment.CenterVertically,
    ) {
        words()
        trailing?.invoke()
    }
}
