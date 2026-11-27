package com.suhel.llamabro.demo.designsystem.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import com.suhel.llamabro.demo.designsystem.foundation.DemoSize
import com.suhel.llamabro.demo.designsystem.foundation.LocalDemoColors

/** A thin progress bar (a download on its row, in the library): the accent over the hairline, 4 dp. */
@Composable
fun ThinBar(fraction: Float, modifier: Modifier = Modifier) {
    Bar(fraction, DemoSize.track, modifier)
}

/**
 * How much of the phone's storage is used, as a 6 dp bar ([used] of [total] bytes). Kept for the Downloads page
 * (stage 4's "Storage" line with the bar); no screen draws it yet.
 */
@Composable
fun StorageBar(used: Long, total: Long, modifier: Modifier = Modifier) {
    Bar(if (total > 0) used.toFloat() / total else 0f, DemoSize.trackThick, modifier)
}

@Composable
private fun Bar(fraction: Float, height: Dp, modifier: Modifier) {
    val colors = LocalDemoColors.current
    val f = fraction.coerceIn(0f, 1f)
    Box(
        modifier
            .fillMaxWidth()
            .height(height)
            .clip(CircleShape)
            .background(colors.hairline)
            .semantics { progressBarRangeInfo = ProgressBarRangeInfo(f, 0f..1f) },
    ) {
        Box(Modifier.fillMaxWidth(f).fillMaxHeight().background(colors.accent))
    }
}
