package com.suhel.llamabro.demo.designsystem.patterns.chat

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import com.suhel.llamabro.demo.designsystem.foundation.DemoSize
import com.suhel.llamabro.demo.designsystem.foundation.DemoSpacing
import com.suhel.llamabro.demo.designsystem.foundation.DemoType
import com.suhel.llamabro.demo.designsystem.foundation.LocalDemoColors

/** A quiet day label between messages ("Today"). */
@Composable
fun DayLabel(text: String, modifier: Modifier = Modifier) {
    Text(
        text,
        modifier.fillMaxWidth(),
        color = LocalDemoColors.current.muted,
        style = DemoType.bodySmall,
        textAlign = TextAlign.Center,
    )
}

/** The divider a mid-chat switch leaves ("Switched to Deep"): hairlines either side of a muted caption. */
@Composable
fun SwitchDivider(text: String, modifier: Modifier = Modifier) {
    val colors = LocalDemoColors.current
    Row(modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.weight(1f).height(DemoSize.hairline).background(colors.hairline))
        Text(text, Modifier.padding(horizontal = DemoSpacing.block), color = colors.muted, style = DemoType.bodySmall)
        Box(Modifier.weight(1f).height(DemoSize.hairline).background(colors.hairline))
    }
}

/** The line under a message held for a model that isn't ready ("Qwen3.5 0.8B will answer the moment it's here"). */
@Composable
fun HeldNote(text: String, modifier: Modifier = Modifier) {
    Text(
        text,
        modifier.fillMaxWidth(),
        color = LocalDemoColors.current.muted,
        style = DemoType.bodySmall,
        textAlign = TextAlign.End,
    )
}
