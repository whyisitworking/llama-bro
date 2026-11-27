package com.suhel.llamabro.demo.designsystem.patterns.chat

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.LayoutDirection
import com.suhel.llamabro.demo.designsystem.R
import com.suhel.llamabro.demo.designsystem.components.DemoIcons
import com.suhel.llamabro.demo.designsystem.components.IconAction
import com.suhel.llamabro.demo.designsystem.components.IconActionStyle
import com.suhel.llamabro.demo.designsystem.foundation.DemoShapes
import com.suhel.llamabro.demo.designsystem.foundation.DemoSpacing
import com.suhel.llamabro.demo.designsystem.foundation.DemoType
import com.suhel.llamabro.demo.designsystem.foundation.LocalDemoColors
import com.suhel.llamabro.demo.designsystem.foundation.subtleFill

/**
 * A code block: the [language] (or "Code") and a copy action over the code in monospace, on a fill one step off the
 * canvas, scrolling sideways instead of wrapping.
 */
@Composable
fun CodeBlock(code: String, onCopy: () -> Unit, modifier: Modifier = Modifier, language: String? = null) {
    val colors = LocalDemoColors.current
    Column(
        modifier
            .fillMaxWidth()
            .background(colors.subtleFill, DemoShapes.codeBlock)
            .padding(start = DemoSpacing.item, bottom = DemoSpacing.item),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                language ?: stringResource(R.string.ds_code),
                Modifier.weight(1f),
                color = colors.muted,
                style = DemoType.labelSmall,
            )
            IconAction(
                icon = DemoIcons.Copy,
                label = stringResource(R.string.ds_copy),
                onClick = onCopy,
                style = IconActionStyle.Muted,
            )
        }
        // code reads left to right whatever the page's direction: in RTL it would start scrolled to its far end
        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
            Text(
                code,
                Modifier.horizontalScroll(rememberScrollState()).padding(end = DemoSpacing.item),
                color = colors.ink,
                style = DemoType.code,
                softWrap = false,
            )
        }
    }
}
