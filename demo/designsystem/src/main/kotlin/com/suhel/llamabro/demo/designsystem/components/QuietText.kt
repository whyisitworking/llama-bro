package com.suhel.llamabro.demo.designsystem.components

import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import com.suhel.llamabro.demo.designsystem.foundation.DemoType
import com.suhel.llamabro.demo.designsystem.foundation.LocalDemoColors

/** A quiet line: [DemoType.bodyMedium] in the muted ink (D185). */
@Composable
fun QuietText(text: String, modifier: Modifier = Modifier, textAlign: TextAlign? = null) {
    Text(
        text,
        modifier,
        color = LocalDemoColors.current.muted,
        style = DemoType.bodyMedium,
        textAlign = textAlign,
    )
}
