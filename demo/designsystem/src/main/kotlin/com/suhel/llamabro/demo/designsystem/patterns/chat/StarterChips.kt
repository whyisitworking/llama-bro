package com.suhel.llamabro.demo.designsystem.patterns.chat

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import com.suhel.llamabro.demo.designsystem.effects.softShadow
import com.suhel.llamabro.demo.designsystem.foundation.DemoShapes
import com.suhel.llamabro.demo.designsystem.foundation.DemoSize
import com.suhel.llamabro.demo.designsystem.foundation.DemoSpacing
import com.suhel.llamabro.demo.designsystem.foundation.DemoType
import com.suhel.llamabro.demo.designsystem.foundation.LocalDemoColors

/**
 * Starter prompts of an empty chat ("Plan my week"), or the recent searches over the Models page's results, as soft
 * chips; tapping one hands its text to [onPick]. [centered] for the empty chat's middle; a list's chips start where
 * its rows do.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun StarterChips(
    items: List<String>,
    onPick: (String) -> Unit,
    modifier: Modifier = Modifier,
    centered: Boolean = true,
) {
    val colors = LocalDemoColors.current
    FlowRow(
        modifier.fillMaxWidth(),
        horizontalArrangement =
            Arrangement.spacedBy(DemoSpacing.block, if (centered) Alignment.CenterHorizontally else Alignment.Start),
    ) {
        for (item in items) {
            Box(
                Modifier
                    .minimumInteractiveComponentSize()
                    .clickable(role = Role.Button, onClick = { onPick(item) }),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    item,
                    Modifier
                        .softShadow(DemoShapes.chip, colors)
                        .background(colors.surface, DemoShapes.chip)
                        .heightIn(min = DemoSize.chip)
                        .padding(horizontal = DemoSpacing.compact)
                        .wrapContentHeight(Alignment.CenterVertically),
                    color = colors.ink,
                    style = DemoType.label,
                )
            }
        }
    }
}
