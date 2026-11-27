package com.suhel.llamabro.demo.designsystem.components

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.semantics.clearAndSetSemantics

/**
 * [content] at the height of the tallest of it and [reserve]: each of [reserve] is measured, never placed (not drawn,
 * not heard, not touched), so a part that changes kind keeps one height (the card's foot at large font, models-page
 * design §4.5). Without [reserve], [content] alone.
 */
@Composable
fun ReserveTallest(
    reserve: List<@Composable () -> Unit>,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    // measured only: never placed, so never drawn or touched, and kept out of the semantics, so never heard
    val silent = reserve.map { part -> @Composable { Box(Modifier.clearAndSetSemantics {}) { part() } } }
    Layout(
        contents = listOf(content) + silent,
        modifier = modifier,
    ) { measurables, constraints ->
        val loose = constraints.copy(minHeight = 0)
        val shown = measurables.first().map { it.measure(loose) }
        val tallest =
            measurables
                .drop(1)
                .flatten()
                .maxOfOrNull { it.measure(loose).height } ?: 0
        val height =
            maxOf(shown.maxOfOrNull { it.height } ?: 0, tallest).coerceIn(constraints.minHeight, constraints.maxHeight)
        layout(constraints.maxWidth, height) {
            shown.forEach { it.place(0, (height - it.height) / 2) }
        }
    }
}
