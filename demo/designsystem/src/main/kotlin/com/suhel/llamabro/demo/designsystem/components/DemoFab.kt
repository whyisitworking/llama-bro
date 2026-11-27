package com.suhel.llamabro.demo.designsystem.components

import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextOverflow
import com.suhel.llamabro.demo.designsystem.effects.glass.LocalBackdrop
import com.suhel.llamabro.demo.designsystem.effects.glass.glass
import com.suhel.llamabro.demo.designsystem.effects.glass.glassClickable
import com.suhel.llamabro.demo.designsystem.effects.softShadow
import com.suhel.llamabro.demo.designsystem.foundation.DemoElevation
import com.suhel.llamabro.demo.designsystem.foundation.DemoShapes
import com.suhel.llamabro.demo.designsystem.foundation.DemoSize
import com.suhel.llamabro.demo.designsystem.foundation.DemoSpacing
import com.suhel.llamabro.demo.designsystem.foundation.DemoType
import com.suhel.llamabro.demo.designsystem.foundation.LocalDemoColors
import com.suhel.llamabro.demo.designsystem.foundation.LocalGlass
import com.suhel.llamabro.demo.designsystem.layout.vertical
import com.suhel.llamabro.demo.designsystem.patterns.models.ink

/** The floating "New chat" button of the chat list layout: accent fill, onAccent text and icon. */
@Composable
fun DemoFab(text: String, icon: ImageVector, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val colors = LocalDemoColors.current
    val shape = DemoShapes.fab
    // floating over a page ([FloatingFrame]'s overlay), a pill of glass in the ink (D148); elsewhere the accent's fill
    val backdrop = LocalBackdrop.current
    val ink = if (backdrop != null) colors.ink else colors.onAccent
    val presses = if (backdrop != null) remember { MutableInteractionSource() } else null
    Row(
        modifier
            .then(
                if (backdrop != null) {
                    Modifier.glass(backdrop, LocalGlass.current.panel, DemoShapes.radiusLarge, presses).clip(shape)
                } else {
                    Modifier
                        .softShadow(shape, colors, DemoElevation.fab)
                        .clip(shape)
                        .background(colors.accent)
                },
            ).glassClickable(presses, glass = backdrop != null, onClick = onClick)
            .heightIn(min = DemoSize.field)
            .padding(horizontal = DemoSpacing.item, vertical = DemoSpacing.block),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(DemoSpacing.block),
    ) {
        Icon(icon, contentDescription = null, tint = ink, modifier = Modifier.size(DemoSize.icon))
        Text(text, color = ink, style = DemoType.title, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}
