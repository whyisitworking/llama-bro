package com.suhel.llamabro.demo.designsystem.patterns.models

import androidx.compose.foundation.layout.Column
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import com.suhel.llamabro.demo.designsystem.foundation.DemoType
import com.suhel.llamabro.demo.designsystem.foundation.LocalDemoColors

/**
 * A model's name in serif, with a second line in sans under it when there is one: its maker ("by Alibaba").
 */
@Composable
fun ModelName(name: String, modifier: Modifier = Modifier, realName: String? = null, centered: Boolean = false) {
    val colors = LocalDemoColors.current
    Column(modifier, horizontalAlignment = if (centered) Alignment.CenterHorizontally else Alignment.Start) {
        Text(name, color = colors.ink, style = DemoType.sheetTitle)
        if (realName != null) Text(realName, color = colors.muted, style = DemoType.bodyMedium)
    }
}
