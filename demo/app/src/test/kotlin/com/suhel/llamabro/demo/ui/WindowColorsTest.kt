package com.suhel.llamabro.demo.ui

import android.app.Application
import android.view.ContextThemeWrapper
import androidx.annotation.AttrRes
import androidx.annotation.StyleRes
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.core.content.withStyledAttributes
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.suhel.llamabro.demo.R
import com.suhel.llamabro.demo.designsystem.foundation.DarkDemoColors
import com.suhel.llamabro.demo.designsystem.foundation.LightDemoColors
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import androidx.core.splashscreen.R as SplashR

/**
 * The window and the splash are drawn from XML, before Compose: both are the theme's canvas token, so the first frame
 * changes nothing behind it.
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35])
class WindowColorsTest {
    @Test
    @Config(qualifiers = "notnight")
    fun theLightWindowAndSplashAreTheCanvas() = assertCanvas(LightDemoColors.canvas)

    @Test
    @Config(qualifiers = "night")
    fun theDarkWindowAndSplashAreTheCanvas() = assertCanvas(DarkDemoColors.canvas)

    private fun assertCanvas(canvas: Color) {
        val expected = canvas.hex()
        assertEquals(expected, colorOf(R.style.Theme_Demo, android.R.attr.windowBackground))
        assertEquals(expected, colorOf(R.style.Theme_Demo_Starting, SplashR.attr.windowSplashScreenBackground))
    }

    private fun colorOf(
        @StyleRes theme: Int,
        @AttrRes attribute: Int,
    ): String {
        var color = 0
        ContextThemeWrapper(ApplicationProvider.getApplicationContext<Application>(), theme)
            .withStyledAttributes(attrs = intArrayOf(attribute)) { color = getColor(0, 0) }
        return Color(color).hex()
    }

    private fun Color.hex() = "#%08X".format(toArgb())
}
