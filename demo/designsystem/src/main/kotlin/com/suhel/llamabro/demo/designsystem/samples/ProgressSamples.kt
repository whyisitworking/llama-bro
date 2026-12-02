package com.suhel.llamabro.demo.designsystem.samples

import androidx.compose.runtime.Composable
import com.suhel.llamabro.demo.designsystem.components.DownloadRing
import com.suhel.llamabro.demo.designsystem.components.ThinBar
import com.suhel.llamabro.demo.designsystem.components.TopBar
import com.suhel.llamabro.demo.designsystem.components.TopBarTitle
import com.suhel.llamabro.demo.designsystem.components.WakeHairline
import com.suhel.llamabro.demo.designsystem.foundation.DemoTheme

/**
 * The download ring beside a model arriving, the wake hairline (sweeping, still, filling to a load's progress,
 * and off), the thin bar and the storage bar.
 */
@Composable
internal fun ProgressSamples() {
    SampleFrame {
        TopBar(
            title = { TopBarTitle("Qwen3.5 0.8B", subtitle = "Arriving · 38% · about 40 s") },
            end = { DownloadRing(0.38f, label = "Arriving · 38% · about 40 s") },
            divider = true,
        )
        WakeHairline(active = true)
        StillHairline()
        WakeHairline(active = true, progress = 0.6f)
        WakeHairline(active = false)
        ThinBar(0.42f)
    }
}

@LightDarkPreviews
@Composable
private fun ProgressPreview() = DemoTheme { ProgressSamples() }
