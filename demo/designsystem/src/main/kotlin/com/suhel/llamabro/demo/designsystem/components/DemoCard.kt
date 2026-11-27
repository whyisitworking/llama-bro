package com.suhel.llamabro.demo.designsystem.components

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import com.suhel.llamabro.demo.designsystem.effects.softShadow
import com.suhel.llamabro.demo.designsystem.foundation.DemoShapes
import com.suhel.llamabro.demo.designsystem.foundation.DemoSize
import com.suhel.llamabro.demo.designsystem.foundation.DemoSpacing
import com.suhel.llamabro.demo.designsystem.foundation.LocalDemoColors

/**
 * A card: 12 dp corners on the surface (the canvas on a sheet), no edge, 16 dp of padding inside. A card on the
 * canvas has the soft shadow. [selected] outlines it 2 dp in the accent: the one signal that a card is chosen.
 * [edgeLabel] ("Default", "Recommended") is a small tonal label on its own line at the top end, inside the card, so it
 * never covers the card's own text.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun DemoCard(
    modifier: Modifier = Modifier,
    selected: Boolean = false,
    edgeLabel: String? = null,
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
            .then(if (selected) Modifier.semantics { this.selected = true } else Modifier)
            .then(if (!onSheet) Modifier.softShadow(shape, colors) else Modifier)
            .clip(shape)
            .background(if (onSheet) colors.canvas else colors.surface)
            .then(if (selected) Modifier.border(DemoSize.selectedStroke, colors.accent, shape) else Modifier)
            .then(
                if (onClick != null || onLongClick != null) {
                    Modifier.combinedClickable(onClick = onClick ?: {}, onLongClick = onLongClick)
                } else {
                    Modifier
                },
            ).padding(contentPadding),
    ) {
        if (edgeLabel != null) {
            EdgeChip(edgeLabel, Modifier.align(Alignment.End))
            Spacer(Modifier.height(DemoSpacing.inline))
        }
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
