package com.suhel.llamabro.demo.designsystem.components

import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import com.suhel.llamabro.demo.designsystem.foundation.DemoType
import com.suhel.llamabro.demo.designsystem.foundation.LocalDemoColors

/** One of the sheet's four facts ("Thinking", "Can think first, or not"): a plain card with a title and a line. */
@Composable
fun FactCard(title: String, line: String, modifier: Modifier = Modifier) {
    val colors = LocalDemoColors.current
    DemoCard(modifier = modifier) {
        Text(title, color = colors.ink, style = DemoType.label)
        Text(line, color = colors.muted, style = DemoType.bodySmall)
    }
}
