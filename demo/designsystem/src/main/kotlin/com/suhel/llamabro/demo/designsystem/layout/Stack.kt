package com.suhel.llamabro.demo.designsystem.layout

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Dp
import com.suhel.llamabro.demo.designsystem.foundation.DemoSpacing

/** [content] stacked top to bottom with [gap] between the parts. */
@Composable
fun Stack(
    gap: Dp,
    modifier: Modifier = Modifier,
    horizontalAlignment: Alignment.Horizontal = Alignment.Start,
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(modifier, Arrangement.spacedBy(gap), horizontalAlignment, content)
}

/** [content] side by side with [gap] between the parts, centred on the cross axis unless told otherwise. */
@Composable
fun Inline(
    gap: Dp,
    modifier: Modifier = Modifier,
    verticalAlignment: Alignment.Vertical = Alignment.CenterVertically,
    content: @Composable RowScope.() -> Unit,
) {
    Row(modifier, Arrangement.spacedBy(gap), verticalAlignment, content)
}

/** A vertical gap of its own, where the parts either side are not in one [Stack]. */
@Composable
fun GapAbove(gap: Dp) {
    Spacer(Modifier.height(gap))
}

/**
 * A lazy list inside a screen that already has the gutter: its items [gap] apart, no side padding of its own; [padding]
 * keeps its ends clear of what floats over them. For a list too long to compose at once that sits under a field or a
 * header.
 */
@Composable
fun LazyStack(
    gap: Dp,
    modifier: Modifier = Modifier,
    state: LazyListState = rememberLazyListState(),
    padding: PaddingValues = PaddingValues(),
    content: LazyListScope.() -> Unit,
) {
    LazyColumn(
        modifier.fillMaxWidth(),
        state = state,
        contentPadding = padding,
        verticalArrangement = Arrangement.spacedBy(gap),
        content = content,
    )
}

/**
 * A body centred in its screen, on the gutter: an empty chat's orb, line and chips; a notice. The parts are [gap]
 * apart.
 */
@Composable
fun Centered(
    modifier: Modifier = Modifier,
    gap: Dp = DemoSpacing.section,
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(
        modifier.fillMaxSize().padding(horizontal = DemoSpacing.gutter),
        Arrangement.spacedBy(gap, Alignment.CenterVertically),
        Alignment.CenterHorizontally,
        content = content,
    )
}

/** A column that scrolls, its parts a [gap] apart: a sheet's list of models. */
@Composable
fun ScrollStack(gap: Dp, modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    Column(modifier.verticalScroll(rememberScrollState()), Arrangement.spacedBy(gap), content = content)
}
