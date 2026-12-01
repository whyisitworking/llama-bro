package com.suhel.llamabro.demo.designsystem.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.semantics.CollectionInfo
import androidx.compose.ui.semantics.CollectionItemInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.collectionInfo
import androidx.compose.ui.semantics.collectionItemInfo
import androidx.compose.ui.semantics.semantics
import com.suhel.llamabro.demo.designsystem.foundation.DemoAlpha
import com.suhel.llamabro.demo.designsystem.foundation.DemoSize
import com.suhel.llamabro.demo.designsystem.foundation.DemoSpacing
import com.suhel.llamabro.demo.designsystem.foundation.DemoType

/** One option of a [ChoiceList]; not [enabled], it can't be picked and its subtitle says why ([ChoiceRow]). */
@Immutable
data class Choice<out T>(val value: T, val title: String, val subtitle: String? = null, val enabled: Boolean = true)

/**
 * Pick one of several with words (Material's radio list, D183): a radio mark at the start of each row, the rows in one
 * card. A row that can come and go keeps the state it remembers: rows are keyed by their [Choice.value].
 */
@Composable
fun <T> ChoiceList(choices: List<Choice<T>>, selected: T?, onSelect: (T) -> Unit, modifier: Modifier = Modifier) {
    val info = CollectionInfo(rowCount = choices.size, columnCount = 1)
    GroupedList(modifier.selectableGroup().semantics { collectionInfo = info }, DividerInset.Choice) {
        choices(choices, selected, onSelect)
    }
}

/** The rows of [choices], for a list that also holds others or is a sheet's. */
fun <T> GroupScope.choices(choices: List<Choice<T>>, selected: T?, onSelect: (T) -> Unit) {
    choices.forEachIndexed { index, choice ->
        row(choice.value) {
            ChoiceRow(
                choice.title,
                selected = choice.value == selected,
                onClick = { onSelect(choice.value) },
                modifier = Modifier.semantics { collectionItemInfo = CollectionItemInfo(index, 1, 0, 1) },
                subtitle = choice.subtitle,
                enabled = choice.enabled,
            )
        }
    }
}

/**
 * One radio row, for a group split across cards or a row with a trailing mark (a size's note): a [RadioMark] at the
 * start, 16 dp from the [title] over its optional [subtitle], the [end] slot after them. The whole row is the target
 * and a radio button to a screen reader. Not [enabled], it does nothing, and its subtitle is still read, as it says
 * why. It is then drawn at [DemoAlpha.DISABLED], unless it is [selected]: what is chosen is always easy to read.
 * Heights are a [ListRow]'s (56 dp, 72 dp with a subtitle).
 */
@Composable
fun ChoiceRow(
    title: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    enabled: Boolean = true,
    end: (@Composable () -> Unit)? = null,
) {
    var lines by remember { mutableIntStateOf(1) }
    // past two lines the mark stays by the first, as a row's glyph does
    val tall = isTall(lines)
    Row(
        modifier
            .fillMaxWidth()
            .alpha(if (enabled || selected) 1f else DemoAlpha.DISABLED)
            .selectable(selected = selected, enabled = enabled, role = Role.RadioButton, onClick = onClick)
            .heightIn(min = if (subtitle != null) DemoSize.rowTwoLine else DemoSize.field)
            .padding(horizontal = DemoSpacing.item, vertical = rowPadding(tall)),
        verticalAlignment = rowAlignment(tall),
        horizontalArrangement = Arrangement.spacedBy(DemoSpacing.item),
    ) {
        RadioMark(selected, Modifier.onFirstLine(tall))
        RowText(
            title = title,
            subtitle = subtitle,
            modifier = Modifier.weight(1f),
            onLines = { lines = it },
            tall = tall,
            titleStyle = DemoType.title,
            trailing = end?.let { { RowTrailing(null, it) } },
        )
    }
}
