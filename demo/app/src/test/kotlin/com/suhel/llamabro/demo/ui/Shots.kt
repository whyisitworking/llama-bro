package com.suhel.llamabro.demo.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.github.takahirom.roborazzi.captureRoboImage
import com.suhel.llamabro.demo.designsystem.foundation.DemoTheme
import com.suhel.llamabro.demo.designsystem.foundation.LocalDemoColors
import com.suhel.llamabro.demo.designsystem.foundation.ThemeMode
import org.junit.Rule

/** Goldens of a screen, 360 dp wide, in light and dark (D219). */
abstract class Shots {
    @get:Rule
    val rule = createComposeRule()

    /** [act] runs once each theme is drawn: a tap that opens what the golden is of. */
    protected fun capture(name: String, fontScale: Float = 1f, act: () -> Unit = {}, content: @Composable () -> Unit) {
        var mode by mutableStateOf(ThemeMode.Light)
        rule.setContent {
            key(mode) {
                val density = LocalDensity.current
                CompositionLocalProvider(LocalDensity provides Density(density.density, fontScale)) {
                    DemoTheme(mode) {
                        Box(Modifier.width(360.dp).background(LocalDemoColors.current.canvas).testTag("shot")) {
                            content()
                        }
                    }
                }
            }
        }
        for (each in listOf(ThemeMode.Light, ThemeMode.Dark)) {
            mode = each
            rule.waitForIdle()
            act()
            rule.waitForIdle()
            rule
                .onNodeWithTag("shot")
                .captureRoboImage("src/test/snapshots/$name-${each.name.lowercase()}.png")
        }
    }
}
