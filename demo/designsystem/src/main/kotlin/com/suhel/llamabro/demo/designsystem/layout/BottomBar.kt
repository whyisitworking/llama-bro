package com.suhel.llamabro.demo.designsystem.layout

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import com.suhel.llamabro.demo.designsystem.foundation.DemoSpacing

/**
 * The bottom of a chat screen, as a [FloatingFrame]'s bottom (which keeps it clear of the navigation bar and the
 * keyboard): the parts stacked a [DemoSpacing.block] apart on the gutter, [DemoSpacing.block] above and below. The
 * message bar and what sits above it (a limit, an edit line) are in it, so they share the gutter with the messages and
 * never stick out past them.
 */
@Composable
fun BottomBar(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    Box(modifier.fillMaxWidth(), contentAlignment = Alignment.BottomCenter) {
        Column(
            Modifier
                .widthIn(max = ContentMaxWidth)
                .fillMaxWidth()
                .gutterContainer()
                .padding(horizontal = DemoSpacing.gutter, vertical = DemoSpacing.block),
        ) {
            Column(Modifier.fillMaxWidth().gutterEdge(), Arrangement.spacedBy(DemoSpacing.block), content = content)
        }
    }
}
