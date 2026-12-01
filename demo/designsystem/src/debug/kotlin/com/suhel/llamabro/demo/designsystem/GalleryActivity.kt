package com.suhel.llamabro.demo.designsystem

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.suhel.llamabro.demo.designsystem.foundation.DemoTheme
import com.suhel.llamabro.demo.designsystem.foundation.DemoType
import com.suhel.llamabro.demo.designsystem.foundation.LocalDemoColors
import com.suhel.llamabro.demo.designsystem.foundation.ThemeMode
import com.suhel.llamabro.demo.designsystem.samples.SampleGroups

/**
 * Every component, light then dark, with the samples `SampleSnapshotsTest` compares with committed screenshots (D178).
 * Debug builds only.
 */
class GalleryActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent { Gallery() }
    }
}

@Composable
private fun Gallery() {
    DemoTheme(ThemeMode.Light) {
        LazyColumn(Modifier.fillMaxSize().background(LocalDemoColors.current.canvas).safeDrawingPadding()) {
            for (mode in listOf(ThemeMode.Light, ThemeMode.Dark)) {
                for (group in SampleGroups) {
                    item(key = "$mode/${group.title}") {
                        DemoTheme(mode) {
                            Column(Modifier.fillMaxWidth().background(LocalDemoColors.current.canvas)) {
                                Text(
                                    "${group.title} · $mode",
                                    Modifier.padding(start = 16.dp, top = 24.dp),
                                    color = LocalDemoColors.current.muted,
                                    style = DemoType.bodySmall,
                                )
                                group.content()
                            }
                        }
                    }
                }
            }
        }
    }
}
