package com.suhel.llamabro.demo.designsystem.patterns.chat

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.github.takahirom.roborazzi.RoborazziOptions
import com.github.takahirom.roborazzi.RoborazziTaskType
import com.github.takahirom.roborazzi.captureRoboImage
import com.suhel.llamabro.demo.designsystem.foundation.DemoTheme
import com.suhel.llamabro.demo.designsystem.foundation.LocalAnimatorDurationScale
import com.suhel.llamabro.demo.designsystem.foundation.ThemeMode
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.awt.image.BufferedImage
import java.io.File
import javax.imageio.ImageIO

/** A reply being written draws its last words fading in, at the end of its last line only (D253). */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35], qualifiers = "w360dp-h640dp")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class FadeEndTest {
    @get:Rule val rule = createComposeRule()

    private fun ink(fadeEnd: Boolean, scale: Float = 1f): Pair<Float, Float> {
        rule.setContent {
            CompositionLocalProvider(LocalAnimatorDurationScale provides scale) {
                DemoTheme(ThemeMode.Light) {
                    Box(Modifier.width(300.dp).background(Color.White).testTag("text")) {
                        MarkdownText(
                            MarkdownBlocks(listOf(MarkdownBlock.Paragraph(listOf(MarkdownSpan(WORDS))))),
                            onCopyCode = {},
                            fadeEnd = fadeEnd,
                        )
                    }
                }
            }
        }
        val file = File("build/measure/fade-end-$fadeEnd-$scale.png")
        rule.onNodeWithTag("text").captureRoboImage(file.path, RoborazziOptions(taskType = RoborazziTaskType.Record))
        val image = ImageIO.read(file)
        val end = inkEnd(image)
        return inkIn(image, 0, image.width / 4) to inkIn(image, end - END, end)
    }

    /** How much ink the columns [from] to [to] hold, a column at a time: the sum of each pixel's darkness. */
    private fun inkIn(image: BufferedImage, from: Int, to: Int): Float {
        var sum = 0f
        for (x in from.coerceAtLeast(0) until to.coerceAtMost(image.width)) {
            for (y in 0 until image.height) sum += 1f - lightness(image.getRGB(x, y))
        }
        return sum / (to - from).coerceAtLeast(1)
    }

    /** The last column with any ink: the end of the one line. */
    private fun inkEnd(image: BufferedImage): Int {
        for (x in image.width - 1 downTo 0) {
            if ((0 until image.height).any { y -> lightness(image.getRGB(x, y)) < INKED }) return x + 1
        }
        return 0
    }

    private fun lightness(argb: Int): Float =
        ((argb shr 16 and 0xFF) + (argb shr 8 and 0xFF) + (argb and 0xFF)) / (3f * 0xFF)

    @Test fun theLastWordsAreFainterWhileTheTextIsWritten() {
        val (start, end) = ink(fadeEnd = true)
        assertTrue("the end ($end) is fainter than the start ($start)", end < start * 0.6f)
    }

    @Test fun finishedTextIsWholeToItsEnd() {
        val (start, end) = ink(fadeEnd = false)
        assertTrue("the end ($end) is as dark as the start ($start)", end > start * 0.6f)
    }

    @Test fun withAnimationsOffNothingFades() {
        val (start, end) = ink(fadeEnd = true, scale = 0f)
        assertTrue("the end ($end) is as dark as the start ($start)", end > start * 0.6f)
    }

    private companion object {
        /** One line of even glyphs, so each part of it holds as much ink as another. */
        const val WORDS = "MMMM MMMM MMMM"

        /** The columns at the line's end that are compared, in pixels: inside the fade. */
        const val END = 12

        /** A pixel darker than this holds ink. */
        const val INKED = 0.9f
    }
}
