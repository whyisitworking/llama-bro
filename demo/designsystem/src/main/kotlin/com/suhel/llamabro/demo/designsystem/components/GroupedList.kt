package com.suhel.llamabro.demo.designsystem.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.suhel.llamabro.demo.designsystem.foundation.DemoSize
import com.suhel.llamabro.demo.designsystem.foundation.DemoSpacing
import com.suhel.llamabro.demo.designsystem.foundation.LocalDemoColors

/**
 * Where a [GroupedList]'s dividers start (D184: a variant, not a flag): [Edge] at the row's own inset, under whatever
 * the row starts with, [Text] where the text of a row that leads with a glyph starts ([DemoSpacing.textStart]), so the
 * divider runs under the words and not under the glyph.
 */
enum class DividerInset(internal val start: Dp) {
    Edge(DemoSpacing.item),
    Text(DemoSpacing.textStart),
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
 * A group of rows in one card (Android's settings pattern): a 1 dp divider between the rows, none after the last,
 * starting where [dividerInset] says. A card of the app's usual 12 dp corners on the surface (the canvas on a sheet).
 * A row that opens a page has a chevron; a group of one is an action ("Get more models").
 */
@Composable
fun GroupedList(
    modifier: Modifier = Modifier,
    dividerInset: DividerInset = DividerInset.Edge,
    content: GroupScope.() -> Unit,
) {
    val colors = LocalDemoColors.current
    val rows = GroupRows().apply(content).rows
    var unkeyed = 0
    DemoCard(modifier.fillMaxWidth(), contentPadding = PaddingValues(0.dp)) {
        rows.forEachIndexed { index, (rowKey, row) ->
            if (index > 0) {
                Box(
                    Modifier
                        .fillMaxWidth()
                        .padding(start = dividerInset.start)
                        .testTag(DsTags.GROUP_DIVIDER)
                        .height(DemoSize.hairline)
                        .background(colors.hairline),
                )
            }
            key(rowKey ?: Slot(unkeyed++)) { row() }
        }
    }
}
