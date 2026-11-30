package com.suhel.llamabro.demo.designsystem.effects.glass

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import com.suhel.llamabro.demo.designsystem.components.DemoIcons
import com.suhel.llamabro.demo.designsystem.components.IconAction
import com.suhel.llamabro.demo.designsystem.foundation.DemoShapes
import com.suhel.llamabro.demo.designsystem.foundation.DemoSize
import com.suhel.llamabro.demo.designsystem.foundation.DemoSpacing
import com.suhel.llamabro.demo.designsystem.foundation.DemoType
import com.suhel.llamabro.demo.designsystem.foundation.LocalDemoColors

/**
 * A sample of the app's glass to tune it by (Settings › Appearance › Glass, D152), for a screen's bottom bar: a chip
 * beside a panel, over the page as it scrolls, so the chips', the panels' and the bar's glass all answer each change at
 * once. They answer a press as glass does (D158) and do nothing else. It says that it is a sample, on a line of its own
 * and on the panel, and has none of the message bar's buttons, so nobody takes it for one (D223).
 */
@Composable
fun GlassPreview(modifier: Modifier = Modifier) {
    val colors = LocalDemoColors.current
    Column(modifier.fillMaxWidth(), Arrangement.spacedBy(DemoSpacing.block)) {
        Text("Sample: press and drag the glass", color = colors.ink, style = DemoType.label)
        Row(
            horizontalArrangement = Arrangement.spacedBy(DemoSpacing.block),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            CompositionLocalProvider(LocalGlassChips provides true) {
                IconAction(DemoIcons.Menu, "A sample button", onClick = {})
            }
            GlassSurface(Modifier.weight(1f), corner = DemoShapes.radiusExtraLarge, onClick = {}) {
                Box(
                    Modifier
                        .fillMaxWidth()
                        .heightIn(min = DemoSize.target)
                        .padding(horizontal = DemoSpacing.item, vertical = DemoSpacing.block),
                    contentAlignment = Alignment.CenterStart,
                ) {
                    Text("Sample panel", color = colors.muted, style = DemoType.body)
                }
            }
        }
    }
}
