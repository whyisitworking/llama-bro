package com.suhel.llamabro.demo.designsystem.samples

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.suhel.llamabro.demo.designsystem.components.EmptyLine
import com.suhel.llamabro.demo.designsystem.components.Logo
import com.suhel.llamabro.demo.designsystem.foundation.DemoTheme
import com.suhel.llamabro.demo.designsystem.layout.vertical
import com.suhel.llamabro.demo.designsystem.patterns.models.ModelName

/** An empty chat's head (the 72 dp logo and its line) and a model's name. */
@Composable
internal fun BrandSamples() {
    SampleFrame {
        Column(Modifier.fillMaxWidth().padding(vertical = 12.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Logo(72.dp, Modifier.padding(bottom = 12.dp))
            EmptyLine("What's on your mind?")
        }
        ModelName("Qwen3.5 0.8B", realName = "by Alibaba · by Alibaba Qwen")
        ModelName("Qwen3.5 4B")
    }
}

@LightDarkPreviews
@Composable
private fun BrandPreview() = DemoTheme { BrandSamples() }
