package com.suhel.llamabro.demo.designsystem.components

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.LayoutDirection
import com.suhel.llamabro.demo.designsystem.effects.rememberLoop
import com.suhel.llamabro.demo.designsystem.foundation.DemoMotion
import com.suhel.llamabro.demo.designsystem.foundation.DemoSize
import com.suhel.llamabro.demo.designsystem.foundation.LocalDemoColors
import com.suhel.llamabro.demo.designsystem.foundation.animationsDisabled

/**
 * The model waking up (demo design §4.3): a fine accent line across the top of the reply area, [DemoSize.trackThin]
 * high. Once the load reports how far it has come, [progress] (0 to 1), the line fills: the accent over a soft accent
 * track, as the download ring does, easing to each new value. Before that, a 30%-wide gradient sweeps across it every
 * 1,400 ms; with animations off it is a static line. Inactive, it keeps its height and draws nothing. The sweep and the
 * fill are read in the draw phase only, so neither recomposes.
 */
@Composable
fun WakeHairline(active: Boolean, modifier: Modifier = Modifier, progress: Float? = null) {
    val colors = LocalDemoColors.current
    val still = animationsDisabled()
    val base =
        modifier
            .testTag(DsTags.WAKE_HAIRLINE)
            .semantics {
                if (active) {
                    stateDescription = "Waking up"
                    if (progress != null) progressBarRangeInfo = ProgressBarRangeInfo(progress.coerceIn(0f, 1f), 0f..1f)
                }
            }.fillMaxWidth()
            .height(DemoSize.trackThin)
            .clip(CircleShape)
    when {
        !active -> {
            Box(base)
        }

        progress != null -> {
            val shown =
                animateFloatAsState(
                    progress.coerceIn(0f, 1f),
                    tween(if (still) 0 else DemoMotion.STANDARD_MILLIS, easing = DemoMotion.standard),
                    label = "wake",
                )
            Box(
                base.drawBehind {
                    drawRect(colors.accentSoft)
                    val filled = size.width * shown.value
                    // it fills from the start edge: the right in a right-to-left language
                    val x = if (layoutDirection == LayoutDirection.Rtl) size.width - filled else 0f
                    drawRect(colors.accent, topLeft = Offset(x, 0f), size = size.copy(width = filled))
                },
            )
        }

        still -> {
            Box(
                base.drawBehind {
                    drawRect(Brush.horizontalGradient(listOf(Color.Transparent, colors.accent, Color.Transparent)))
                },
            )
        }

        else -> {
            val sweep = rememberLoop(DemoMotion.SWEEP_MILLIS)
            Box(
                base.drawBehind {
                    val band = size.width * DemoMotion.SWEEP_WIDTH_FRACTION
                    val start = -band + sweep.value * (size.width + band)
                    drawRect(
                        Brush.horizontalGradient(
                            listOf(Color.Transparent, colors.accent, Color.Transparent),
                            startX = start,
                            endX = start + band,
                        ),
                    )
                },
            )
        }
    }
}
