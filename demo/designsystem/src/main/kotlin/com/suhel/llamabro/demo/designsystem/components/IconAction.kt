package com.suhel.llamabro.demo.designsystem.components

import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import com.suhel.llamabro.demo.designsystem.effects.glass.LocalBackdrop
import com.suhel.llamabro.demo.designsystem.effects.glass.LocalGlassChips
import com.suhel.llamabro.demo.designsystem.effects.glass.chipGlass
import com.suhel.llamabro.demo.designsystem.effects.glass.glass
import com.suhel.llamabro.demo.designsystem.effects.glass.glassClickable
import com.suhel.llamabro.demo.designsystem.foundation.DemoSize
import com.suhel.llamabro.demo.designsystem.foundation.LocalDemoColors
import com.suhel.llamabro.demo.designsystem.foundation.LocalGlass

/** An [IconAction]'s look: the glyph's size and ink. [Quiet] is the small muted glyph of the actions under a reply. */
enum class IconActionStyle(internal val small: Boolean, internal val muted: Boolean) {
    Standard(small = false, muted = false),
    Muted(small = false, muted = true),
    Small(small = true, muted = false),
    Quiet(small = true, muted = true),
}

/**
 * An icon with a 48 dp touch target; [label] is what a screen reader says. The [style] sets the glyph's size
 * ([DemoSize.icon] or [DemoSize.iconSmall]) and ink (ink or muted); the target stays 48 dp (D184). A [mark] puts a
 * small dot in the accent at the glyph's top end (a search's filters changed from their defaults) and is what a screen
 * reader hears as the action's state; the dot is the only sign, so it needs no word beside the icon.
 */
@Composable
fun IconAction(
    icon: ImageVector,
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    style: IconActionStyle = IconActionStyle.Standard,
    mark: String? = null,
) {
    val colors = LocalDemoColors.current
    val glyph = if (style.small) DemoSize.iconSmall else DemoSize.icon
    val backdrop = LocalBackdrop.current.takeIf { LocalGlassChips.current }
    // a chip of glass answers its press itself (D158)
    val presses = if (backdrop != null) remember { MutableInteractionSource() } else null
    Box(
        modifier
            .size(DemoSize.target)
            .chipGlass(backdrop, LocalGlass.current.chip, presses)
            .clip(CircleShape)
            .glassClickable(presses, glass = backdrop != null, onClick = onClick)
            .then(if (mark != null) Modifier.semantics { stateDescription = mark } else Modifier),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            icon,
            contentDescription = label,
            tint = if (style.muted) colors.muted else colors.ink,
            modifier = Modifier.size(glyph),
        )
        if (mark != null) {
            // on the glyph's top-end corner, inside the target, so the target's size and the row around it hold still
            Box(Modifier.size(glyph), contentAlignment = Alignment.TopEnd) {
                Box(Modifier.size(DemoSize.dot).background(colors.accent, CircleShape))
            }
        }
    }
}
