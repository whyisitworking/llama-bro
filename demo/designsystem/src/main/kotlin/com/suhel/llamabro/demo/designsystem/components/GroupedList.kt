package com.suhel.llamabro.demo.designsystem.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.suhel.llamabro.demo.designsystem.effects.softShadow
import com.suhel.llamabro.demo.designsystem.foundation.DemoShapes
import com.suhel.llamabro.demo.designsystem.foundation.DemoSize
import com.suhel.llamabro.demo.designsystem.foundation.DemoSpacing
import com.suhel.llamabro.demo.designsystem.foundation.LocalDemoColors

/**
 * Where a list's dividers start: where its rows' text does (docs/design/design-system.md, rule 4). [Edge] for rows that
 * start with their words, [Text] after a 24 dp glyph ([DemoSpacing.textStart]), [Choice] after a [RadioMark] and [Ring]
 * after a download's ring. Every row of one list starts the same way.
 */
enum class DividerInset(internal val start: Dp) {
    Edge(DemoSpacing.item),
    Text(DemoSpacing.textStart),
    Choice(DemoSpacing.item + DemoSize.radioMark + DemoSpacing.item),
    Ring(DemoSpacing.item + DemoSize.panelRing + DemoSpacing.item),
}

/** Where a row is in its list's card, which says which of the card's corners and edges it draws. */
enum class GroupPlace(internal val first: Boolean, internal val last: Boolean) {
    Only(true, true),
    First(true, false),
    Middle(false, false),
    Last(false, true),
    ;

    companion object {
        /** The place of the row at [index] of [count]. */
        fun of(index: Int, count: Int): GroupPlace = of(first = index == 0, last = index == count - 1)

        /** The place of a row that is the [first] or the [last] of its list, or both. */
        fun of(first: Boolean, last: Boolean): GroupPlace = entries.first { it.first == first && it.last == last }
    }
}

/**
 * One row of a list, drawn as its part of the list's card: the corners of the ends it is at, the divider over it unless
 * it is first, and the card's shadow only where the card ends. A lazy list draws its rows with this one by one, with no
 * gap between them, as a list too long for a [GroupedList], which draws its own with it: both are one look.
 */
@Composable
fun GroupRow(
    place: GroupPlace,
    modifier: Modifier = Modifier,
    dividerInset: DividerInset = DividerInset.Edge,
    content: @Composable () -> Unit,
) {
    val colors = LocalDemoColors.current
    val onSheet = LocalOnSheet.current
    val shape = place.shape()
    Column(
        modifier
            .fillMaxWidth()
            .then(if (onSheet) Modifier else Modifier.withinJoins(place).softShadow(shape, colors))
            .clip(shape)
            .background(if (onSheet) colors.canvas else colors.surface),
    ) {
        if (!place.first) {
            Box(
                Modifier
                    .fillMaxWidth()
                    .padding(start = dividerInset.start)
                    .testTag(DsTags.GROUP_DIVIDER)
                    .height(DemoSize.hairline)
                    .background(colors.hairline),
            )
        }
        content()
    }
}

/** The card's corners at the ends a row is at; square where it joins another. */
internal fun GroupPlace.shape(): Shape {
    val top = if (first) DemoShapes.radiusMedium else DemoSpacing.none
    val bottom = if (last) DemoShapes.radiusMedium else DemoSpacing.none
    return RoundedCornerShape(topStart = top, topEnd = top, bottomEnd = bottom, bottomStart = bottom)
}

/** Keeps a row's shadow off the rows it joins: it is cut at those edges and free at the others. */
private fun Modifier.withinJoins(place: GroupPlace): Modifier =
    if (place == GroupPlace.Only) {
        this
    } else {
        drawWithContent {
            val free = size.maxDimension
            clipRect(
                left = -free,
                top = if (place.first) -free else 0f,
                right = size.width + free,
                bottom = if (place.last) size.height + free else size.height,
            ) { this@drawWithContent.drawContent() }
        }
    }

/**
 * Where a [GroupedList]'s rows are added, as a ColumnScope is a Column's: only the adding, with no state of its own to
 * read, so it is honestly immutable; the rows are collected by a private implementation.
 */
@Immutable
interface GroupScope {
    /**
     * Adds a row to the group. A row that can come and go above others gives a [key] that is its own (a setting's
     * name), so the rows after it keep the state they remember (a slider's drag); by default a row is its place among
     * the rows without a key, so a keyed row coming or going shifts none of them.
     */
    fun row(key: Any? = null, content: @Composable () -> Unit)
}

/** What a [GroupedList] collects: its rows, in order. */
private class GroupRows : GroupScope {
    val rows = mutableListOf<Pair<Any?, @Composable () -> Unit>>()

    override fun row(key: Any?, content: @Composable () -> Unit) {
        rows += key to content
    }
}

/** The fallback key of a row given none: its place among the unkeyed rows, which cannot equal a caller's key. */
private data class Slot(val n: Int)

/**
 * A list: its rows in one card with a 1 dp divider between them, starting where [dividerInset] says (the app's one list
 * style, docs/design/design-system.md, decision 1). A card of the app's usual 12 dp corners on the surface (the canvas
 * on a sheet). A row that opens a page has a chevron; a list of one is an action ("Get more models").
 */
@Composable
fun GroupedList(
    modifier: Modifier = Modifier,
    dividerInset: DividerInset = DividerInset.Edge,
    content: GroupScope.() -> Unit,
) {
    val rows = GroupRows().apply(content).rows
    var unkeyed = 0
    Column(modifier.fillMaxWidth().testTag(DsTags.CARD_SURFACE)) {
        rows.forEachIndexed { index, (rowKey, row) ->
            key(rowKey ?: Slot(unkeyed++)) {
                GroupRow(GroupPlace.of(index, rows.size), dividerInset = dividerInset, content = row)
            }
        }
    }
}
