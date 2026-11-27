package com.suhel.llamabro.demo.designsystem.components

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.unit.dp
import com.suhel.llamabro.demo.designsystem.effects.glass.LocalGlassChips
import com.suhel.llamabro.demo.designsystem.foundation.DemoSize
import com.suhel.llamabro.demo.designsystem.foundation.DemoSpacing
import com.suhel.llamabro.demo.designsystem.foundation.LocalDemoColors

/**
 * A screen's top bar, 64 dp (Material's small app bar): an optional [start] (menu, back), the [title] taking the rest,
 * an optional [end] (new chat, the download ring). Its actions are glass chips you can see (D148), so the bar keeps
 * the page's 16 dp gutter, not Material's 4 dp for a bare icon: a chip's edge, or a plain title's first letter, lines
 * up with the cards and the fields under it; the title keeps 12 dp from a chip beside it. [divider] draws the hairline
 * under it.
 */
@Composable
fun TopBar(
    title: @Composable () -> Unit,
    modifier: Modifier = Modifier,
    start: (@Composable () -> Unit)? = null,
    end: (@Composable RowScope.() -> Unit)? = null,
    divider: Boolean = false,
) {
    val colors = LocalDemoColors.current
    Row(
        modifier
            .fillMaxWidth()
            .heightIn(min = DemoSize.topBar)
            .then(
                if (divider) {
                    Modifier.drawBehind {
                        val stroke = DemoSize.hairline.toPx()
                        val y = size.height - stroke / 2
                        drawLine(colors.hairline, Offset(0f, y), Offset(size.width, y), strokeWidth = stroke)
                    }
                } else {
                    Modifier
                },
            ).padding(horizontal = DemoSpacing.gutter),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // on a floating bar its actions and a title that opens something are chips of glass (D148)
        CompositionLocalProvider(LocalGlassChips provides true) {
            if (start != null) start()
            Box(
                Modifier.weight(1f).padding(
                    start = if (start != null) DemoSpacing.compact else 0.dp,
                    end = if (end != null) DemoSpacing.compact else 0.dp,
                ),
            ) { title() }
            if (end != null) end()
        }
    }
}

/**
 * A top bar with a [BackAction] when [onBack] is not null, and the page's [title] ([TopBarTitle]) after it; with no
 * Back the title starts on the gutter. [end] is as in the bar above (D185).
 */
@Composable
fun TopBar(
    title: String,
    onBack: (() -> Unit)?,
    modifier: Modifier = Modifier,
    end: (@Composable RowScope.() -> Unit)? = null,
) {
    TopBar(
        title = { TopBarTitle(title) },
        modifier = modifier,
        start = onBack?.let { back -> { BackAction(back) } },
        end = end,
    )
}
