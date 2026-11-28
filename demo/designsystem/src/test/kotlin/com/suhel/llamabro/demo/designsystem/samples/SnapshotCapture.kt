package com.suhel.llamabro.demo.designsystem.samples

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.ComposeContentTestRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.github.takahirom.roborazzi.captureRoboImage
import com.suhel.llamabro.demo.designsystem.foundation.DemoTheme
import com.suhel.llamabro.demo.designsystem.foundation.LocalAnimatorDurationScale
import com.suhel.llamabro.demo.designsystem.foundation.LocalDemoColors
import com.suhel.llamabro.demo.designsystem.foundation.ThemeMode

/**
 * Records [content], [width] wide and as tall as it is (up to 2,400 dp), in light and dark to
 * `src/test/snapshots/<name>-light.png` and `-dark.png` (D178). One composition, keyed on the mode so that the dark
 * capture starts from fresh state; animations are off (the duration scale is 0), so a capture is one fixed frame.
 */
internal fun ComposeContentTestRule.captureLightAndDark(
    name: String,
    width: Dp = 360.dp,
    content: @Composable () -> Unit,
) {
    var mode by mutableStateOf(ThemeMode.Light)
    setContent {
        key(mode) {
            CompositionLocalProvider(LocalAnimatorDurationScale provides 0f) {
                DemoTheme(mode) {
                    Box(Modifier.width(width).heightIn(max = 2400.dp).background(LocalDemoColors.current.canvas)) {
                        content()
                    }
                }
            }
        }
    }
    for (each in listOf(ThemeMode.Light, ThemeMode.Dark)) {
        mode = each
        waitForIdle()
        onRoot().captureRoboImage("src/test/snapshots/$name-${each.name.lowercase()}.png")
    }
}
