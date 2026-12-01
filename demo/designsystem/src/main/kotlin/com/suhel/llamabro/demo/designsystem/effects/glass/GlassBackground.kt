package com.suhel.llamabro.demo.designsystem.effects.glass

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.clearAndSetSemantics
import com.suhel.llamabro.demo.designsystem.components.DsTags
import com.suhel.llamabro.demo.designsystem.foundation.DemoShapes
import com.suhel.llamabro.demo.designsystem.foundation.DemoSize
import com.suhel.llamabro.demo.designsystem.foundation.DemoSpacing
import com.suhel.llamabro.demo.designsystem.foundation.DemoType
import com.suhel.llamabro.demo.designsystem.foundation.GlassColours
import com.suhel.llamabro.demo.designsystem.foundation.LocalDemoColors

/**
 * What the Glass page scrolls under its sample ([GlassPreview]): colours, which show a split of colours and a tint,
 * then text, which shows a blur and a refraction, then the colours again (D229): where the first ones start above the
 * sample, as on a tall phone under a short tab, they can't be scrolled under it. A screen reader skips it all: it says
 * nothing.
 */
@Composable
fun GlassBackground(modifier: Modifier = Modifier) {
    Column(
        modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(DemoSpacing.compact),
    ) {
        Colours()
        Text(WORDS, Modifier.clearAndSetSemantics {}, color = LocalDemoColors.current.reply, style = DemoType.replyBody)
        Colours()
    }
}

@Composable
private fun Colours() {
    Box(
        Modifier
            .fillMaxWidth()
            .height(DemoSize.glassColoursHeight)
            .clip(DemoShapes.card)
            .background(Bands)
            .testTag(DsTags.GLASS_COLOURS),
    )
}

/** Each colour from where the one before it ends: an edge between them shows what the glass does to it. */
private val Bands =
    Brush.linearGradient(
        *GlassColours
            .flatMapIndexed { i, colour ->
                listOf(i.toFloat() / GlassColours.size to colour, (i + 1f) / GlassColours.size to colour)
            }.toTypedArray(),
    )

/** Enough to go on under the sample once the colours are past it. */
private val WORDS =
    List(4) {
        "The quick brown fox jumps over the lazy dog. Pack my box with five dozen liquor jugs. " +
            "How quickly daft jumping zebras vex."
    }.joinToString(" ")
