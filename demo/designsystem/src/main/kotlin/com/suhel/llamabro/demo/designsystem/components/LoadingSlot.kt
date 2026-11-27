package com.suhel.llamabro.demo.designsystem.components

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
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import com.suhel.llamabro.demo.designsystem.effects.rememberLoop
import com.suhel.llamabro.demo.designsystem.foundation.DemoMotion
import com.suhel.llamabro.demo.designsystem.foundation.DemoSize
import com.suhel.llamabro.demo.designsystem.foundation.LocalDemoColors
import com.suhel.llamabro.demo.designsystem.foundation.animationsDisabled

/**
 * A slot for a bar that is not always there (a search's first page loading): it always takes [DemoSize.track] of
 * height, so the list under it doesn't jump when the bar comes and goes. [active] draws an indeterminate bar, a band
 * of accent sweeping across a soft accent track (still, with animations off); inactive, nothing.
 */
@Composable
fun LoadingSlot(active: Boolean, modifier: Modifier = Modifier) {
    val colors = LocalDemoColors.current
    val still = animationsDisabled()
    val slot = modifier.fillMaxWidth().height(DemoSize.track)
    if (!active) {
        Box(slot)
        return
    }
    val sweep = if (still) null else rememberLoop(DemoMotion.SWEEP_MILLIS)
    Box(
        slot
            .semantics { stateDescription = "Loading" }
            .clip(CircleShape)
            .drawBehind {
                drawRect(colors.accentSoft)
                val band = size.width * DemoMotion.SWEEP_WIDTH_FRACTION
                val start = if (sweep == null) (size.width - band) / 2 else -band + sweep.value * (size.width + band)
                drawRect(colors.accent, topLeft = Offset(start, 0f), size = Size(band, size.height))
            },
    )
}
