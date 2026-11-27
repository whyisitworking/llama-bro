package com.suhel.llamabro.demo.designsystem.patterns.chat

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import com.suhel.llamabro.demo.designsystem.R
import com.suhel.llamabro.demo.designsystem.components.DemoIcons
import com.suhel.llamabro.demo.designsystem.effects.glass.LocalBackdrop
import com.suhel.llamabro.demo.designsystem.effects.glass.glass
import com.suhel.llamabro.demo.designsystem.effects.glass.glassClickable
import com.suhel.llamabro.demo.designsystem.effects.softShadow
import com.suhel.llamabro.demo.designsystem.foundation.DemoMotion
import com.suhel.llamabro.demo.designsystem.foundation.DemoSize
import com.suhel.llamabro.demo.designsystem.foundation.DemoSpacing
import com.suhel.llamabro.demo.designsystem.foundation.LocalDemoColors
import com.suhel.llamabro.demo.designsystem.foundation.LocalGlass

/**
 * The "back to the latest message" button of a chat scrolled away from its end: a 40 dp raised circle (in a 48 dp
 * target) with a down arrow, 8 dp above the bottom of the list. It is [visible] while there is more below, growing in
 * and fading like Material's floating button, and shrinking away quicker.
 */
@Composable
fun JumpToLatest(visible: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier) {
    AnimatedVisibility(
        visible,
        modifier,
        enter =
            fadeIn(tween(DemoMotion.ENTER_MILLIS, easing = DemoMotion.enter)) +
                scaleIn(tween(DemoMotion.ENTER_MILLIS, easing = DemoMotion.enter), DemoMotion.POP_SCALE),
        exit =
            fadeOut(tween(DemoMotion.EXIT_MILLIS, easing = DemoMotion.exit)) +
                scaleOut(tween(DemoMotion.EXIT_MILLIS, easing = DemoMotion.exit), DemoMotion.POP_SCALE),
    ) { JumpButton(onClick) }
}

@Composable
private fun JumpButton(onClick: () -> Unit) {
    val colors = LocalDemoColors.current
    Box(Modifier.padding(bottom = DemoSpacing.block).minimumInteractiveComponentSize()) {
        // over a page ([FloatingFrame]'s overlay), glass with a panel's denser veil, so its chevron reads over the bent
        // text under it (D148); elsewhere a raised surface
        val backdrop = LocalBackdrop.current
        val presses = if (backdrop != null) remember { MutableInteractionSource() } else null
        Box(
            Modifier
                .size(DemoSize.control)
                .then(
                    if (backdrop != null) {
                        Modifier.glass(backdrop, LocalGlass.current.panel, interactions = presses).clip(CircleShape)
                    } else {
                        Modifier
                            .softShadow(CircleShape, colors)
                            .clip(CircleShape)
                            .background(colors.surface)
                            .border(DemoSize.hairline, colors.hairline, CircleShape)
                    },
                ).glassClickable(presses, glass = backdrop != null, onClick = onClick),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                DemoIcons.ChevronDown,
                contentDescription = stringResource(R.string.ds_jump_to_latest),
                tint = colors.ink,
                modifier = Modifier.size(DemoSize.icon),
            )
        }
    }
}
