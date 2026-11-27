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
import androidx.compose.ui.unit.dp
import com.suhel.llamabro.demo.designsystem.foundation.DemoSpacing

/**
 * The gaps a screen may use, by what they mean (the design system v2 spec, section 2). A screen names a [Gap] and never
 * a number, so the same relationship is the same distance on every screen: the gap *around* a group is larger than
 * the gap *inside* it, and a reader sees what belongs together.
 */
enum class Gap(internal val size: Dp) {
    /** No gap: rows of one list that carry their own height. */
    None(0.dp),

    /** Inside one unit: a title and its subtitle, a message and its meta line, a label and its field. */
    Inline(DemoSpacing.inline),

    /** Between the blocks of one unit: a reply's paragraph, list and code block; the cards of one list. */
    Block(DemoSpacing.block),

    /** A little more than [Block]: the model rows of the Models page, apart enough to read as one each (D123). */
    Compact(DemoSpacing.compact),

    /** Between units: two replies of one speaker, the parts of a card, the blocks of a sheet. */
    Item(DemoSpacing.item),

    /** Between sections, and between turns (the question and its answer). */
    Section(DemoSpacing.section),

    /** Around a hero or an empty state. */
    Hero(DemoSpacing.hero),
}

/** [content] stacked top to bottom with [gap] between the parts. */
@Composable
fun Stack(
    gap: Gap,
    modifier: Modifier = Modifier,
    horizontalAlignment: Alignment.Horizontal = Alignment.Start,
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(modifier, Arrangement.spacedBy(gap.size), horizontalAlignment, content)
}

/** [content] side by side with [gap] between the parts, centred on the cross axis unless told otherwise. */
@Composable
fun Inline(
    gap: Gap,
    modifier: Modifier = Modifier,
    verticalAlignment: Alignment.Vertical = Alignment.CenterVertically,
    content: @Composable RowScope.() -> Unit,
) {
    Row(modifier, Arrangement.spacedBy(gap.size), verticalAlignment, content)
}

/** A vertical gap of its own, where the parts either side are not in one [Stack]. */
@Composable
fun GapAbove(gap: Gap) {
    Spacer(Modifier.height(gap.size))
}

/**
 * A lazy list inside a screen that already has the gutter: its items [gap] apart, no side padding of its own; [padding]
 * keeps its ends clear of what floats over them. For a list too long to compose at once that sits under a field or a
 * header.
 */
@Composable
fun LazyStack(
    gap: Gap,
    modifier: Modifier = Modifier,
    state: LazyListState = rememberLazyListState(),
    padding: PaddingValues = PaddingValues(),
    content: LazyListScope.() -> Unit,
) {
    LazyColumn(
        modifier.fillMaxWidth(),
        state = state,
        contentPadding = padding,
        verticalArrangement = Arrangement.spacedBy(gap.size),
        content = content,
    )
}

/**
 * A body centred in its screen, on the gutter: an empty chat's orb, line and chips; a notice. The parts are [gap]
 * apart.
 */
@Composable
fun Centered(modifier: Modifier = Modifier, gap: Gap = Gap.Section, content: @Composable ColumnScope.() -> Unit) {
    Column(
        modifier.fillMaxSize().padding(horizontal = DemoSpacing.gutter),
        Arrangement.spacedBy(gap.size, Alignment.CenterVertically),
        Alignment.CenterHorizontally,
        content = content,
    )
}

/** A column that scrolls, its parts a [gap] apart: a sheet's list of models. */
@Composable
fun ScrollStack(gap: Gap, modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    Column(modifier.verticalScroll(rememberScrollState()), Arrangement.spacedBy(gap.size), content = content)
}
