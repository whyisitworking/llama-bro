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
import androidx.compose.ui.unit.dp
import com.suhel.llamabro.demo.designsystem.foundation.DemoSize
import com.suhel.llamabro.demo.designsystem.foundation.DemoSpacing
import com.suhel.llamabro.demo.designsystem.foundation.LocalDemoColors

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
 * A group of rows in one card (Android's settings pattern): a 1 dp divider, inset 16 dp, between the rows, none after
 * the last. A card of the app's usual 12 dp corners on the surface (the canvas on a sheet). A row that opens a page
 * has a chevron; a group of one is an action ("Get more models").
 */
@Composable
fun GroupedList(modifier: Modifier = Modifier, content: GroupScope.() -> Unit) {
    val colors = LocalDemoColors.current
    val rows = GroupRows().apply(content).rows
    var unkeyed = 0
    DemoCard(modifier.fillMaxWidth(), contentPadding = PaddingValues(0.dp)) {
        rows.forEachIndexed { index, (rowKey, row) ->
            if (index > 0) {
                Box(
                    Modifier
                        .fillMaxWidth()
                        .padding(
                            start = DemoSpacing.item,
                        ).height(DemoSize.hairline)
                        .background(colors.hairline),
                )
            }
            key(rowKey ?: Slot(unkeyed++)) { row() }
        }
    }
}
