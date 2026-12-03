package com.suhel.llamabro.demo.designsystem.patterns.chat

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import com.suhel.llamabro.demo.designsystem.foundation.DemoShapes
import com.suhel.llamabro.demo.designsystem.foundation.DemoSize
import com.suhel.llamabro.demo.designsystem.foundation.DemoSpacing
import com.suhel.llamabro.demo.designsystem.foundation.DemoType
import com.suhel.llamabro.demo.designsystem.foundation.LocalDemoColors

/**
 * Starter prompts of an empty chat ("Plan my week"), or the recent searches over the Models page's results, as soft
 * chips (a tonal fill, not a raised surface, D188); tapping one hands its text to [onPick]. [centered] for the empty
 * chat's middle; a list's chips start where its rows do.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun StarterChips(
    items: List<String>,
    onPick: (String) -> Unit,
    modifier: Modifier = Modifier,
    centered: Boolean = true,
) {
    FlowRow(
        modifier.fillMaxWidth(),
        horizontalArrangement =
            Arrangement.spacedBy(DemoSpacing.block, if (centered) Alignment.CenterHorizontally else Alignment.Start),
    ) {
        for (item in items) SoftChip(item, onPick)
    }
}

/**
 * Searches to tap, as [StarterChips]' soft chips, in two lines that scroll sideways together (D250): the first item
 * starts the top line, the second the bottom one, and so on, so the lines stagger. Each line is as tall as its
 * chips, so large text grows them rather than cutting them. The lines start where a list's rows do.
 */
@Composable
fun ChipRows(items: List<String>, onPick: (String) -> Unit, modifier: Modifier = Modifier) {
    Column(
        modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState()),
    ) {
        for (line in 0 until LINES) {
            Row(horizontalArrangement = Arrangement.spacedBy(DemoSpacing.block)) {
                items.filterIndexed { index, _ -> index % LINES == line }.forEach { SoftChip(it, onPick) }
            }
        }
    }
}

private const val LINES = 2

/** One soft chip: a tonal fill, its whole 48 dp target tappable. */
@Composable
private fun SoftChip(item: String, onPick: (String) -> Unit) {
    val colors = LocalDemoColors.current
    Box(
        Modifier
            .minimumInteractiveComponentSize()
            .clickable(role = Role.Button, onClick = { onPick(item) }),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            item,
            Modifier
                .background(colors.accentSoft, DemoShapes.chip)
                .heightIn(min = DemoSize.chip)
                .padding(horizontal = DemoSpacing.compact)
                .wrapContentHeight(Alignment.CenterVertically),
            color = colors.ink,
            style = DemoType.label,
        )
    }
}
