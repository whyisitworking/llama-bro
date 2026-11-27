package com.suhel.llamabro.demo.designsystem.layout

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalInspectionMode
import com.suhel.llamabro.demo.designsystem.foundation.DemoMotion
import com.suhel.llamabro.demo.designsystem.foundation.DemoSpacing

/**
 * The messages of a chat: a lazy column on the gutter, the turns a [DemoSpacing.section] apart, [DemoSpacing.item]
 * above the first and below the last, edge to edge under the floating bars whose heights are [bars] (D148). Meta lines
 * (time, speed) are inside a message, [DemoSpacing.inline] from its text. Rows move with [messageMotion]. The
 * [overlay] is laid out clear of the bars.
 */
@Composable
fun MessageColumn(
    state: LazyListState,
    modifier: Modifier = Modifier,
    bars: PaddingValues = PaddingValues(),
    overlay: @Composable BoxScope.() -> Unit = {},
    content: LazyListScope.() -> Unit,
) {
    // the messages fade in when the list first shows (the first message of a new chat, a chat opening), since rows that
    // are there from the start do not fade in by themselves. A preview runs no effects: it starts shown
    val still = LocalInspectionMode.current
    val shown = remember { Animatable(if (still) 1f else 0f) }
    LaunchedEffect(shown) { shown.animateTo(1f, tween(DemoMotion.ENTER_MILLIS, easing = DemoMotion.enter)) }
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        LazyColumn(
            modifier
                .fillMaxHeight()
                .widthIn(max = ContentMaxWidth)
                .fillMaxWidth()
                .graphicsLayer { alpha = shown.value },
            state,
            contentPadding =
                bars.vertical(DemoSpacing.item, horizontal = DemoSpacing.gutter),
            verticalArrangement = Arrangement.spacedBy(DemoSpacing.section),
            content = content,
        )
        Box(Modifier.matchParentSize().padding(bars.vertical()), content = overlay)
    }
}
