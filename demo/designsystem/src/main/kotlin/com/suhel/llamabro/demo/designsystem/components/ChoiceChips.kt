package com.suhel.llamabro.demo.designsystem.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import com.suhel.llamabro.demo.designsystem.foundation.DemoSize
import com.suhel.llamabro.demo.designsystem.foundation.DemoSpacing
import com.suhel.llamabro.demo.designsystem.foundation.DemoType
import com.suhel.llamabro.demo.designsystem.foundation.LocalDemoColors

/**
 * One choice among a few short options ("Most downloaded", "Newest"): chips that wrap onto as many lines as they need,
 * the chosen one filled with the accent and its label in the on-accent ink (D183: an outline is for picture cards); the
 * others on a hairline with a muted label. Each is a radio button to a screen reader, and a whole touch target.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ChoiceChips(options: List<String>, selected: Int, onSelect: (Int) -> Unit, modifier: Modifier = Modifier) {
    val colors = LocalDemoColors.current
    FlowRow(
        modifier.selectableGroup(),
        horizontalArrangement = Arrangement.spacedBy(DemoSpacing.block),
    ) {
        options.forEachIndexed { index, option ->
            val on = index == selected
            Box(
                Modifier
                    .minimumInteractiveComponentSize()
                    .clip(CircleShape)
                    .then(
                        if (on) {
                            Modifier.background(colors.accent)
                        } else {
                            Modifier.border(DemoSize.hairline, colors.hairline, CircleShape)
                        },
                    ).selectable(selected = on, role = Role.RadioButton, onClick = { onSelect(index) })
                    .heightIn(min = DemoSize.chip)
                    .padding(horizontal = DemoSpacing.compact),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    option,
                    color = if (on) colors.onAccent else colors.muted,
                    style = DemoType.label,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}
