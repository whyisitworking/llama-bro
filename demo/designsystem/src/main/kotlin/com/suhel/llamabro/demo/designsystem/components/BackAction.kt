package com.suhel.llamabro.demo.designsystem.components

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier

/** The Back action every top bar and card uses: [DemoIcons.Back], "Back" (D185). */
@Composable
fun BackAction(onBack: () -> Unit, modifier: Modifier = Modifier, style: IconActionStyle = IconActionStyle.Standard) {
    IconAction(DemoIcons.Back, "Back", onBack, modifier, style)
}
