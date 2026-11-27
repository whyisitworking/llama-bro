package com.suhel.llamabro.demo.designsystem.components

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import com.suhel.llamabro.demo.designsystem.foundation.DemoMotion
import com.suhel.llamabro.demo.designsystem.foundation.DemoSize
import com.suhel.llamabro.demo.designsystem.foundation.LocalDemoColors
import com.suhel.llamabro.demo.designsystem.foundation.ringTrack

/**
 * The download ring beside a model's name while it arrives: the accent arc over a soft accent track, easing to each
 * new [fraction]. [label] ("Arriving · 38% · about 40 s") is what a screen reader says. [frozen] draws the arc in the
 * muted ink: a download that is paused or stopped keeps its amount but is not moving (models-page design §4.5).
 */
@Composable
fun DownloadRing(
    fraction: Float,
    modifier: Modifier = Modifier,
    label: String? = null,
    size: Dp = DemoSize.ring,
    frozen: Boolean = false,
    /** False draws each [fraction] as it comes: a panel whose words say the bytes moves its arc with them. */
    eases: Boolean = true,
) {
    val colors = LocalDemoColors.current
    val animated by animateFloatAsState(
        fraction.coerceIn(0f, 1f),
        tween(DemoMotion.STANDARD_MILLIS, easing = DemoMotion.standard),
        label = "ring",
    )
    val shown = if (eases) animated else fraction.coerceIn(0f, 1f)
    Canvas(
        modifier.size(size).semantics {
            progressBarRangeInfo = ProgressBarRangeInfo(fraction.coerceIn(0f, 1f), 0f..1f)
            if (label != null) contentDescription = label
        },
    ) {
        val stroke = DemoSize.ringStroke.toPx()
        val inset = stroke / 2
        val arcSize = Size(this.size.width - stroke, this.size.height - stroke)
        drawArc(colors.ringTrack, 0f, 360f, false, Offset(inset, inset), arcSize, style = Stroke(stroke))
        drawArc(
            if (frozen) colors.muted else colors.accent,
            -90f,
            360f * shown,
            false,
            Offset(inset, inset),
            arcSize,
            style = Stroke(stroke, cap = StrokeCap.Round),
        )
    }
}
