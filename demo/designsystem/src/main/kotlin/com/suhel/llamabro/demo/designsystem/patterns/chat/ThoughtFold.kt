package com.suhel.llamabro.demo.designsystem.patterns.chat

import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import com.suhel.llamabro.demo.designsystem.R
import com.suhel.llamabro.demo.designsystem.components.DemoIcons
import com.suhel.llamabro.demo.designsystem.effects.rememberLoop
import com.suhel.llamabro.demo.designsystem.foundation.DemoMotion
import com.suhel.llamabro.demo.designsystem.foundation.DemoShapes
import com.suhel.llamabro.demo.designsystem.foundation.DemoSize
import com.suhel.llamabro.demo.designsystem.foundation.DemoSpacing
import com.suhel.llamabro.demo.designsystem.foundation.DemoType
import com.suhel.llamabro.demo.designsystem.foundation.LocalDemoColors
import com.suhel.llamabro.demo.designsystem.foundation.animationsDisabled
import com.suhel.llamabro.demo.designsystem.foundation.subtleFill
import com.suhel.llamabro.demo.designsystem.patterns.models.ink

/**
 * A reply's thinking: [seconds] is null while it thinks; [expanded] shows [text]. While thinking the live text can
 * be opened too.
 */
@Immutable
data class ThoughtState(val seconds: Int?, val expanded: Boolean, val text: String)

/**
 * "Thought for 4 s ›" folded above a reply ("Thinking ›" while it thinks); tapping opens the thoughts, muted and
 * italic.
 */
@Composable
fun ThoughtFold(state: ThoughtState, onToggle: () -> Unit, modifier: Modifier = Modifier) {
    val colors = LocalDemoColors.current
    val label =
        if (state.seconds != null) {
            stringResource(R.string.ds_thought_for, state.seconds)
        } else {
            stringResource(R.string.ds_thinking)
        }
    Column(
        modifier.fillMaxWidth().animateContentSize(tween(DemoMotion.STANDARD_MILLIS, easing = DemoMotion.standard)),
    ) {
        // a real 48 dp row, the label centred in it: a touch target that reaches past its row is cut by the parent's
        // bounds, and accessibility services (and the checks) see only what's left (F130). The row's height above and
        // below the line is the gap to what follows
        Box(
            Modifier
                .heightIn(min = DemoSize.target)
                .clip(DemoShapes.chip)
                .clickable(role = Role.Button, onClickLabel = label, onClick = onToggle)
                .semantics { contentDescription = label },
            contentAlignment = Alignment.CenterStart,
        ) {
            val turn by animateFloatAsState(
                if (state.expanded) QUARTER_TURN else 0f,
                tween(DemoMotion.STANDARD_MILLIS, easing = DemoMotion.standard),
                label = "chevron",
            )
            Row(Modifier.padding(end = DemoSpacing.inline), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    label,
                    if (state.seconds == null) Modifier.shimmer() else Modifier,
                    color = colors.muted,
                    style = DemoType.bodyMedium,
                )
                Icon(
                    DemoIcons.ChevronRight,
                    contentDescription = null,
                    tint = colors.muted,
                    modifier = Modifier.size(DemoSize.iconSmall).graphicsLayer { rotationZ = turn },
                )
            }
        }
        if (state.expanded && state.text.isNotEmpty()) {
            Text(
                state.text,
                Modifier
                    // the reply follows a block below the open thought
                    .padding(bottom = DemoSpacing.block)
                    .fillMaxWidth()
                    .background(colors.subtleFill, DemoShapes.card)
                    .padding(DemoSpacing.item),
                color = colors.muted,
                style = DemoType.thought,
            )
        }
    }
}

private const val QUARTER_TURN = 90f

/**
 * A soft band of ink sweeping across muted text, again and again: the text is still being made ("Thinking"). It draws
 * over the text only, on the same loop as the wake hairline, and holds still with animations off.
 */
@Composable
private fun Modifier.shimmer(): Modifier {
    if (animationsDisabled()) return this
    val ink = LocalDemoColors.current.ink
    val sweep = rememberLoop(DemoMotion.SWEEP_MILLIS)
    return graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
        .drawWithContent {
            drawContent()
            val band = size.width * SHIMMER_WIDTH_FRACTION
            val start = -band + sweep.value * (size.width + band)
            drawRect(
                Brush.horizontalGradient(listOf(Color.Transparent, ink, Color.Transparent), start, start + band),
                blendMode = BlendMode.SrcAtop,
            )
        }
}

/** The band is wider on a short word than the wake line's is on the screen. */
private const val SHIMMER_WIDTH_FRACTION = 0.6f
