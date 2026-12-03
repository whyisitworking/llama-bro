package com.suhel.llamabro.demo.designsystem.layout

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import com.suhel.llamabro.demo.designsystem.foundation.DemoSize
import com.suhel.llamabro.demo.designsystem.foundation.DemoSpacing
import com.suhel.llamabro.demo.designsystem.foundation.LocalGlass

/**
 * A home that is a header over a list of full-width rows (the Chat list layout): the [topBar] and the [header] (on the
 * gutter, its parts a [DemoSpacing.block] apart, [DemoSpacing.item] under it) float together (D148); the [body], a
 * list, scrolls under them with the floating layers' heights as its padding, and fades under the header (D175,
 * D222). Its rows (a [ChatRow], a [ListRow]) carry
 * their own 16 dp, or with [gutter] the body is on the gutter (the Models page's cards). A [fab] floats at the bottom
 * end, on the gutter, clear of the navigation bar and of what floats over the bottom.
 */
@Composable
fun ListHomeScreen(
    topBar: @Composable () -> Unit,
    header: @Composable ColumnScope.() -> Unit,
    modifier: Modifier = Modifier,
    fab: (@Composable () -> Unit)? = null,
    gutter: Boolean = false,
    body: @Composable (PaddingValues) -> Unit,
) {
    FloatingFrame(
        // a share of this taller layer would ease out behind the header, and the list would show sharp under it
        topEase = DemoSize.headerFade + LocalGlass.current.bar.fade,
        top = {
            Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                topBar()
                Column(
                    Modifier
                        .widthIn(max = ContentMaxWidth)
                        .fillMaxWidth()
                        .gutterContainer()
                        .padding(horizontal = DemoSpacing.gutter)
                        // as far under the bar as what follows is under it (D250)
                        .padding(top = HeaderTop, bottom = DemoSpacing.item),
                ) {
                    Column(
                        Modifier.fillMaxWidth().gutterEdge(),
                        Arrangement.spacedBy(DemoSpacing.block),
                        content = header,
                    )
                }
            }
        },
        modifier = modifier.fillMaxSize(),
        // the FAB floats over the list, outside it, so its glass draws the list under it (D148)
        overlay = { bars ->
            if (fab != null) {
                Box(
                    Modifier
                        .align(Alignment.BottomEnd)
                        .padding(bars.bottomOnly())
                        .padding(DemoSpacing.gutter),
                ) { fab() }
            }
        },
    ) { bars ->
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
            Box(
                Modifier
                    .widthIn(max = ContentMaxWidth)
                    .fillMaxWidth()
                    .then(
                        if (gutter) Modifier.gutterContainer().padding(horizontal = DemoSpacing.gutter) else Modifier,
                    ),
            ) { body(bars) }
        }
    }
}

/** The header's room under the top bar: what its first list item has under it, the 48 dp targets' insets aside. */
private val HeaderTop = DemoSpacing.item
