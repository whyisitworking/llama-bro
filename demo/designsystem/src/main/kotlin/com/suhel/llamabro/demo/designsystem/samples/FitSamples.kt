package com.suhel.llamabro.demo.designsystem.samples

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.unit.dp
import com.suhel.llamabro.demo.designsystem.components.DemoIcons
import com.suhel.llamabro.demo.designsystem.foundation.DemoTheme
import com.suhel.llamabro.demo.designsystem.foundation.DemoType
import com.suhel.llamabro.demo.designsystem.foundation.LocalDemoColors
import com.suhel.llamabro.demo.designsystem.patterns.models.CapabilityIcons
import com.suhel.llamabro.demo.designsystem.patterns.models.FitKey
import com.suhel.llamabro.demo.designsystem.patterns.models.FitLevel
import com.suhel.llamabro.demo.designsystem.patterns.models.FitSymbol
import com.suhel.llamabro.demo.designsystem.patterns.models.FitText
import com.suhel.llamabro.demo.designsystem.patterns.models.ModelFactsLine

/** Every fit level's words in its ink. */
@Composable
internal fun FitSamples() {
    val c = LocalDemoColors.current
    SampleFrame {
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            FitLevel.entries.forEach { FitText("$it", it) }
        }
    }
}

/** The five fit figures at their 20 dp with their words, their key, and the capability icons with and without words. */
@Composable
internal fun FitSymbolSamples() {
    val c = LocalDemoColors.current
    val words = listOf("Runs great", "Runs well", "Slow here", "Too big", "Can't chat")
    SampleFrame {
        FitLevel.entries.forEachIndexed { i, level ->
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                FitSymbol(level, words[i])
                Text(words[i], color = c.muted, style = DemoType.label)
            }
        }
        // the key "What's a model?" teaches them with
        FitKey(FitLevel.entries.zip(words))
        val capabilities = listOf(DemoIcons.CapabilityThinks to "Thinks", DemoIcons.CapabilityImages to "Sees images")
        // the card's quiet line: the maker, the capabilities as icons, the fit symbol (D123)
        ModelFactsLine("Alibaba Qwen", capabilities, fit = FitLevel.Well, fitDescription = "Runs well")
        // a row's quiet hints: the capability icons, and a Hugging Face result's download count
        CapabilityIcons(capabilities, "1.2M downloads")
    }
}

@LightDarkPreviews
@Composable
private fun FitPreview() = DemoTheme { FitSamples() }

@LightDarkPreviews
@Composable
private fun FitSymbolPreview() = DemoTheme { FitSymbolSamples() }
