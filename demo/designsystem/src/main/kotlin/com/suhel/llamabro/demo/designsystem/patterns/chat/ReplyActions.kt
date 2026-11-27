package com.suhel.llamabro.demo.designsystem.patterns.chat

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import com.suhel.llamabro.demo.designsystem.components.IconAction
import com.suhel.llamabro.demo.designsystem.components.IconActionStyle
import com.suhel.llamabro.demo.designsystem.foundation.DemoMotion
import com.suhel.llamabro.demo.designsystem.foundation.DemoSize
import com.suhel.llamabro.demo.designsystem.foundation.animationsDisabled

/**
 * The actions under a reply (copy, share, regenerate, details): [ReplyAction]s whose glyphs line up with the
 * reply's text edge. Each glyph sits in the middle of its 48 dp target, so the row starts half the difference earlier,
 * mirrored in RTL. With [easeIn] the row eases in under the reply when it is first composed, growing from nothing and
 * fading in (D146), at once with animations off; the caller says so only for a reply that has just finished. Without
 * it the row is there at once. A caller that stops composing it removes it at once.
 */
@Composable
fun ReplyActions(modifier: Modifier = Modifier, easeIn: Boolean = true, content: @Composable RowScope.() -> Unit) {
    val still = animationsDisabled()
    val shown = remember { MutableTransitionState(!easeIn) }.apply { targetState = true }
    AnimatedVisibility(
        shown,
        enter =
            if (still) {
                EnterTransition.None
            } else {
                expandVertically(tween(DemoMotion.STANDARD_MILLIS, easing = DemoMotion.standard)) +
                    fadeIn(tween(DemoMotion.STANDARD_MILLIS))
            },
        exit = ExitTransition.None,
    ) {
        Row(
            modifier.fillMaxWidth().offset(x = -(DemoSize.target - DemoSize.iconSmall) / 2),
            verticalAlignment = Alignment.CenterVertically,
            content = content,
        )
    }
}

/** One action under a reply: a muted 18 dp glyph in a 48 dp target ([IconActionStyle.Quiet], D185). */
@Composable
fun ReplyAction(icon: ImageVector, label: String, onClick: () -> Unit, modifier: Modifier = Modifier) {
    IconAction(icon, label, onClick, modifier, IconActionStyle.Quiet)
}
