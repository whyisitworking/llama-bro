package com.suhel.llamabro.demo.designsystem.patterns.models

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import com.suhel.llamabro.demo.designsystem.components.DemoCard
import com.suhel.llamabro.demo.designsystem.components.PrimaryButton
import com.suhel.llamabro.demo.designsystem.foundation.DemoShapes
import com.suhel.llamabro.demo.designsystem.foundation.DemoSpacing
import com.suhel.llamabro.demo.designsystem.foundation.DemoType
import com.suhel.llamabro.demo.designsystem.foundation.LocalDemoColors
import com.suhel.llamabro.demo.designsystem.layout.isLargeText

/**
 * The one model a phone without any is offered: its [name] and [fit] symbol, what it is best for ([purpose]), what
 * getting it takes ([cost], "3.4 GB · about 8 min"), and [get], the page's one filled button, which goes under the
 * words at a large font. The card opens the model's own ([onClick]).
 */
@Composable
fun PickCard(
    name: String,
    purpose: String,
    cost: String,
    fit: FitLevel?,
    fitDescription: String,
    get: String,
    onGet: () -> Unit,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = LocalDemoColors.current
    DemoCard(modifier.fillMaxWidth(), onClick = onClick, shape = DemoShapes.row) {
        Column(verticalArrangement = Arrangement.spacedBy(DemoSpacing.inline)) {
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(DemoSpacing.block),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(name, Modifier.weight(1f), color = colors.ink, style = DemoType.title)
                if (fit != null) FitSymbol(fit, fitDescription)
            }
            Text(purpose, color = colors.ink, style = DemoType.bodyMedium)
            if (isLargeText()) {
                Text(cost, color = colors.muted, style = DemoType.bodySmall)
                PrimaryButton(get, onGet, Modifier.fillMaxWidth())
            } else {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(DemoSpacing.block),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(cost, Modifier.weight(1f), color = colors.muted, style = DemoType.bodySmall)
                    PrimaryButton(get, onGet)
                }
            }
        }
    }
}
