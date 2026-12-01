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
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import com.suhel.llamabro.demo.designsystem.components.DemoIcons
import com.suhel.llamabro.demo.designsystem.components.IconAction
import com.suhel.llamabro.demo.designsystem.foundation.DemoShapes
import com.suhel.llamabro.demo.designsystem.foundation.DemoSize
import com.suhel.llamabro.demo.designsystem.foundation.DemoSpacing
import com.suhel.llamabro.demo.designsystem.foundation.DemoType
import com.suhel.llamabro.demo.designsystem.foundation.GlassTier
import com.suhel.llamabro.demo.designsystem.foundation.LocalDemoColors
import com.suhel.llamabro.demo.designsystem.foundation.LocalGlass
import com.suhel.llamabro.demo.designsystem.foundation.LocalGlassTier

/**
 * A sample of the app's glass to tune it by (Settings › Appearance › Glass, D152), for a screen's bottom bar: a chip,
 * a field and, where sheets are glass ([SheetsAreGlass]), a sheet, always in the same places over the page as it
 * scrolls, so that every kind's glass and the bar's answer each change at once. The chip and the field answer a press
 * as glass does (D158), and a sheet doesn't, as in the app. They do nothing else. It says that it is a sample, and has
 * none of the message bar's buttons, so nobody takes it for one (D223).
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
                SampleName("Field")
            }
            if (SheetsAreGlass) {
                val sheet = LocalGlass.current.sheet
                Box(
                    Modifier
                        .weight(1f)
                        .glass(LocalBackdrop.current, sheet, DemoShapes.radiusMedium, answersTouch = false)
                        .clip(DemoShapes.card),
                ) { SampleName("Sheet") }
            }
        }
    }
}

/** Whether a sheet is drawn as glass: only with a lens and every pass; elsewhere it is plain. */
val SheetsAreGlass: Boolean
    @Composable
    @ReadOnlyComposable
    get() = !GlassFillsInstead && LocalGlassTier.current == GlassTier.Full

@Composable
private fun SampleName(name: String) {
    Box(
        Modifier
            .fillMaxWidth()
            .heightIn(min = DemoSize.target)
            .padding(horizontal = DemoSpacing.item, vertical = DemoSpacing.block),
        contentAlignment = Alignment.Center,
    ) {
        Text(name, color = LocalDemoColors.current.muted, style = DemoType.body)
    }
}
