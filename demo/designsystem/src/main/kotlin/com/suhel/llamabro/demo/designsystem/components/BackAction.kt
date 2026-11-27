package com.suhel.llamabro.demo.designsystem.components

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import com.suhel.llamabro.demo.designsystem.R

/** The Back action every top bar and card uses: [DemoIcons.Back], "Back" (D185). */
@Composable
fun BackAction(onBack: () -> Unit, modifier: Modifier = Modifier, style: IconActionStyle = IconActionStyle.Standard) {
    IconAction(DemoIcons.Back, stringResource(R.string.ds_back), onBack, modifier, style)
}
