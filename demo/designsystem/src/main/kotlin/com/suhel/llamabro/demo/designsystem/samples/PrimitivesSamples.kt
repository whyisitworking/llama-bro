package com.suhel.llamabro.demo.designsystem.samples

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.suhel.llamabro.demo.designsystem.components.DemoCard
import com.suhel.llamabro.demo.designsystem.components.DemoIcons
import com.suhel.llamabro.demo.designsystem.components.IconAction
import com.suhel.llamabro.demo.designsystem.components.TopBar
import com.suhel.llamabro.demo.designsystem.components.TopBarTitle
import com.suhel.llamabro.demo.designsystem.foundation.DemoSpacing
import com.suhel.llamabro.demo.designsystem.foundation.DemoTheme
import com.suhel.llamabro.demo.designsystem.foundation.DemoType
import com.suhel.llamabro.demo.designsystem.foundation.LocalDemoColors
import com.suhel.llamabro.demo.designsystem.layout.Screen
import com.suhel.llamabro.demo.designsystem.layout.Section
import com.suhel.llamabro.demo.designsystem.layout.Stack

/**
 * A [Screen] with two [Section]s of cards: the gutter on the left and right, [DemoSpacing.section] between the
 * sections, the label [DemoSpacing.inline] above its cards and the cards [DemoSpacing.block] apart. What every screen
 * is made of.
 */
@Composable
internal fun ScreenSamples() {
    val colors = LocalDemoColors.current
    Screen(
        topBar = {
            TopBar(
                title = { TopBarTitle("Models") },
                start = { IconAction(DemoIcons.Back, "Back", onClick = {}) },
            )
        },
        modifier = Modifier.height(480.dp).background(colors.canvas),
        scrolls = false,
    ) {
        Section("On this phone") {
            for (name in listOf("Qwen3.5 0.8B", "Gemma 3 4B")) {
                DemoCard(Modifier.fillMaxWidth()) {
                    Text(name, color = colors.ink, style = DemoType.title)
                    Text("Qwen3.5 0.8B · 0.7 GB", color = colors.muted, style = DemoType.bodyMedium)
                }
            }
        }
        Section("Downloading") {
            DemoCard(Modifier.fillMaxWidth()) {
                Text("Deep", color = colors.ink, style = DemoType.title)
            }
        }
    }
}

/** Every [DemoSpacing] gap drawn as a bar between two blocks, to see the scale. */
@Composable
internal fun GapSamples() {
    val colors = LocalDemoColors.current
    SampleFrame {
        val gaps =
            listOf(
                "Inline" to DemoSpacing.inline,
                "Block" to DemoSpacing.block,
                "Compact" to DemoSpacing.compact,
                "Item" to DemoSpacing.item,
                "Section" to DemoSpacing.section,
                "Hero" to DemoSpacing.hero,
            )
        for ((name, gap) in gaps) {
            Text("$name · ${gap.value.toInt()} dp", color = colors.muted, style = DemoType.bodySmall)
            Stack(gap) {
                repeat(2) { Text("A block", Modifier.fillMaxWidth().background(colors.accentSoft), color = colors.ink) }
            }
        }
    }
}

@LightDarkPreviews
@Composable
private fun ScreenSamplesPreview() = DemoTheme { ScreenSamples() }

@LightDarkPreviews
@Composable
private fun GapSamplesPreview() = DemoTheme { GapSamples() }
