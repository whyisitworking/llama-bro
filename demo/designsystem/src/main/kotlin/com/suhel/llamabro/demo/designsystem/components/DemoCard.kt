package com.suhel.llamabro.demo.designsystem.components

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.platform.testTag
import com.suhel.llamabro.demo.designsystem.effects.softShadow
import com.suhel.llamabro.demo.designsystem.foundation.DemoShapes
import com.suhel.llamabro.demo.designsystem.foundation.DemoSpacing
import com.suhel.llamabro.demo.designsystem.foundation.LocalDemoColors

/**
 * A card: 12 dp corners on the surface (the canvas on a sheet), no edge, 16 dp of padding inside. A card on the
 * canvas has the soft shadow. It is never outlined: a choice says it is chosen with its mark.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun DemoCard(
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
    onLongClick: (() -> Unit)? = null,
    contentPadding: PaddingValues = PaddingValues(DemoSpacing.item),
    shape: Shape = DemoShapes.card,
    content: @Composable ColumnScope.() -> Unit,
) {
    val colors = LocalDemoColors.current
    val onSheet = LocalOnSheet.current
    Column(
        modifier
            .testTag(DsTags.CARD_SURFACE)
            .then(if (!onSheet) Modifier.softShadow(shape, colors) else Modifier)
            .clip(shape)
            .background(if (onSheet) colors.canvas else colors.surface)
            .then(
                if (onClick != null || onLongClick != null) {
                    Modifier.combinedClickable(onClick = onClick ?: {}, onLongClick = onLongClick)
                } else {
                    Modifier
                },
            ).padding(contentPadding),
    ) {
        content()
    }
}

/**
 * The small label at a card's top end or a row's end: "Default" in the switcher, "Recommended" on a quant. A tonal
 * [StatusPill], so it no longer outweighs the name beside it; a long label ellipsises.
 */
@Composable
fun EdgeChip(text: String, modifier: Modifier = Modifier) {
    StatusPill(text, modifier)
}
