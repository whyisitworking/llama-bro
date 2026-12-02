package com.suhel.llamabro.demo.designsystem.samples

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.suhel.llamabro.demo.designsystem.components.DemoCard
import com.suhel.llamabro.demo.designsystem.components.DemoIcons
import com.suhel.llamabro.demo.designsystem.components.EdgeChip
import com.suhel.llamabro.demo.designsystem.components.IconAction
import com.suhel.llamabro.demo.designsystem.components.IconActionStyle
import com.suhel.llamabro.demo.designsystem.components.PrimaryButton
import com.suhel.llamabro.demo.designsystem.components.SheetFrame
import com.suhel.llamabro.demo.designsystem.components.SheetHeader
import com.suhel.llamabro.demo.designsystem.foundation.DemoTheme
import com.suhel.llamabro.demo.designsystem.foundation.DemoType
import com.suhel.llamabro.demo.designsystem.foundation.LocalDemoColors
import com.suhel.llamabro.demo.designsystem.layout.vertical
import com.suhel.llamabro.demo.designsystem.patterns.models.FitLevel
import com.suhel.llamabro.demo.designsystem.patterns.models.PickCard
import com.suhel.llamabro.demo.designsystem.patterns.models.ink

/** The one card that is not a list, a model offered first, and the small label beside a name. */
@Composable
internal fun SurfacesSamples() {
    SampleFrame {
        PickCard(
            "Qwen3.5 4B",
            "Thinks it through",
            "3.4 GB · about 8 min",
            FitLevel.Well,
            "Runs well",
            "Get",
            onGet = {},
            onClick = {},
        )
        EdgeChip("Recommended")
    }
}

/** The pick sheet of first-run.html: names, about, the tinted fit line, four facts, Get and the source. */
@Composable
internal fun SheetSamples() {
    val c = LocalDemoColors.current
    SampleFrame {
        SheetFrame {
            SheetHeader("Qwen3.5 0.8B") {
                IconAction(DemoIcons.OpenExternal, "Open on Hugging Face", {}, style = IconActionStyle.Small)
            }
            Text(
                "Small and quick. Good for short questions, quick rewrites and casual chat. For long documents or " +
                    "tricky reasoning, Gemma 3 4B or Deep do better.",
                Modifier.padding(vertical = 10.dp),
                color = c.muted,
                style = DemoType.body,
            )
            DemoCard(modifier = Modifier.fillMaxWidth()) {
                // the fit's word in its own ink, as a pick card showed it
                Text(
                    "Runs great on this phone",
                    color = FitLevel.Great.ink(c),
                    style = DemoType.label,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            PrimaryButton("Get Qwen3.5 0.8B", onClick = {}, modifier = Modifier.fillMaxWidth())
            Text(
                "From Hugging Face",
                Modifier.fillMaxWidth().padding(top = 10.dp),
                color = c.muted,
                style = DemoType.bodySmall,
                textAlign = TextAlign.Center,
            )
        }
    }
}

@LightDarkPreviews
@Composable
private fun SurfacesPreview() = DemoTheme { SurfacesSamples() }

@LightDarkPreviews
@Composable
private fun SheetPreview() = DemoTheme { SheetSamples() }
