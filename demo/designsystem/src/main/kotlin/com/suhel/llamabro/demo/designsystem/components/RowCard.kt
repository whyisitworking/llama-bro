package com.suhel.llamabro.demo.designsystem.components

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.unit.dp
import com.suhel.llamabro.demo.designsystem.foundation.DemoAlpha

/**
 * A card that holds a [ListRow] edge to edge: [selected] outlines it in the accent, the one signal that a choice is
 * made. For a list of choices (the sizes of a model, the models of a library) where each row is its own card.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun RowCard(
    modifier: Modifier = Modifier,
    selected: Boolean = false,
    onClick: (() -> Unit)? = null,
    onLongClick: (() -> Unit)? = null,
    /** False for a choice that can't be made (a size already on the phone): drawn at [DemoAlpha.DISABLED]. */
    available: Boolean = true,
    content: @Composable ColumnScope.() -> Unit,
) {
    DemoCard(
        modifier.fillMaxWidth().then(if (available) Modifier else Modifier.alpha(DemoAlpha.DISABLED)),
        selected = selected,
        onClick = onClick,
        onLongClick = onLongClick,
        contentPadding = PaddingValues(0.dp),
        content = content,
    )
}
