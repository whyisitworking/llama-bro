package com.suhel.llamabro.demo.designsystem.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.coerceAtLeast
import androidx.compose.ui.unit.dp
import com.suhel.llamabro.demo.designsystem.foundation.DemoSize
import com.suhel.llamabro.demo.designsystem.foundation.DemoSpacing
import com.suhel.llamabro.demo.designsystem.foundation.DemoType
import com.suhel.llamabro.demo.designsystem.foundation.LocalDemoColors

/**
 * A sheet's [title] on the gutter, in [DemoType.sheetTitle], with an optional [trailing] action at the end of its row
 * (a [QuietButton] or an [IconAction]). The row is a touch target tall either way, so every sheet's title is at one
 * height. A title too long for one line wraps, and the action stays on its first line.
 * A screen reader hears the title as a heading.
 */
@Composable
fun SheetHeader(title: String, modifier: Modifier = Modifier, trailing: (@Composable () -> Unit)? = null) {
    val line = with(LocalDensity.current) { DemoType.sheetTitle.lineHeight.toDp() }
    // centres the first line on the target an action has
    val drop = ((DemoSize.target - line) / 2).coerceAtLeast(0.dp)
    Row(modifier.fillMaxWidth().heightIn(min = DemoSize.target), Arrangement.spacedBy(DemoSpacing.block)) {
        Text(
            title,
            Modifier.weight(1f).padding(top = drop).semantics { heading() },
            color = LocalDemoColors.current.ink,
            style = DemoType.sheetTitle,
        )
        trailing?.invoke()
    }
}
