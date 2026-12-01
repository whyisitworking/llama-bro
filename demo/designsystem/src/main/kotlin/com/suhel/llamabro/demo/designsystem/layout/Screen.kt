package com.suhel.llamabro.demo.designsystem.layout

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Dp
import com.suhel.llamabro.demo.designsystem.foundation.DemoSize
import com.suhel.llamabro.demo.designsystem.foundation.DemoSpacing

/**
 * The widest a screen's content gets: Material's own cap for a sheet (640 dp). A phone is narrower, so nothing changes
 * there; on a tablet or a phone on its side the content is a readable column in the middle, its gutter measured from
 * the column's edge, and not a line of text 700 dp long.
 */
internal val ContentMaxWidth = DemoSize.contentMaxWidth

/**
 * A screen: the [topBar] floating over the body (D148), the body on the gutter with an [DemoSpacing.item] above its
 * first part and below its last, its parts [DemoSpacing.section] apart. The body scrolls under the bar unless
 * [scrolls] is false (a screen with nothing to scroll; one that scrolls a list of its own builds on [FloatingFrame]
 * instead). With [centred] the body is in the middle of the room between the bars, where it fits there. A [bottomBar]
 * floats over the body's bottom, as a chat's message bar does, the body's end kept clear of
 * it. The screen owns the gutter: a part never pads itself to reach it.
 */
@Composable
fun Screen(
    topBar: @Composable () -> Unit,
    modifier: Modifier = Modifier,
    scrolls: Boolean = true,
    gap: Dp = DemoSpacing.section,
    centred: Boolean = false,
    bottomBar: @Composable () -> Unit = {},
    content: @Composable ColumnScope.() -> Unit,
) {
    FloatingFrame(topBar, modifier.fillMaxSize(), bottom = bottomBar) { bars ->
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
            Column(
                Modifier
                    .widthIn(max = ContentMaxWidth)
                    .fillMaxWidth()
                    .fillMaxHeight()
                    .gutterContainer()
                    .then(if (scrolls) Modifier.verticalScroll(rememberScrollState()) else Modifier)
                    .padding(horizontal = DemoSpacing.gutter)
                    .padding(bars.vertical(DemoSpacing.item)),
                // a scrolling column is still at least as tall as the screen, so it has room to centre in
                verticalArrangement = if (centred) Arrangement.Center else Arrangement.Top,
            ) {
                Column(
                    Modifier
                        .fillMaxWidth()
                        .then(if (scrolls) Modifier else Modifier.fillMaxHeight())
                        .gutterEdge(),
                    Arrangement.spacedBy(gap),
                    content = content,
                )
            }
        }
    }
}

/** The tallest a list may be inside a sheet before it scrolls: about six rows of a model's files. */
internal fun Modifier.sheetListMaxHeight(): Modifier = heightIn(max = DemoSize.sheetListMaxHeight)

/** The gutter on every side: for a part that sits alone on a canvas, such as a share card or a preview's frame. */
fun Modifier.gutterPadding(): Modifier = padding(DemoSpacing.gutter)

/** The widest the Sidebar layout's drawer gets: Material's 360 dp, less the strip of the screen left to tap away. */
fun Modifier.drawerWidth(): Modifier = widthIn(max = DemoSize.drawerWidth)
