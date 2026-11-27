package com.suhel.llamabro.demo.designsystem.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import com.suhel.llamabro.demo.designsystem.foundation.DemoSpacing
import com.suhel.llamabro.demo.designsystem.foundation.DemoType
import com.suhel.llamabro.demo.designsystem.foundation.LocalDemoColors

/** A page's opening words: [lead] in body ink, [detail] under it in bodyMedium muted, a block apart (D185). */
@Composable
fun PageIntro(lead: String, modifier: Modifier = Modifier, detail: String? = null) {
    val colors = LocalDemoColors.current
    Column(modifier, verticalArrangement = Arrangement.spacedBy(DemoSpacing.block)) {
        Text(lead, color = colors.ink, style = DemoType.body)
        if (detail != null) Text(detail, color = colors.muted, style = DemoType.bodyMedium)
    }
}
