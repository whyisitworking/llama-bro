package com.suhel.llamabro.demo.designsystem.components

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.Dp
import com.suhel.llamabro.demo.designsystem.R
import com.suhel.llamabro.demo.designsystem.foundation.DemoSize
import com.suhel.llamabro.demo.designsystem.foundation.LocalDemoColors

/** The two sizes the logo is drawn at. */
enum class LogoSize(internal val size: Dp) {
    /** First run's hero. */
    Hero(DemoSize.markHero),

    /** An empty chat. */
    Empty(DemoSize.markEmpty),
}

/** The logo at one of the app's two sizes. */
@Composable
fun Logo(size: LogoSize, modifier: Modifier = Modifier) {
    Logo(size.size, modifier)
}

/**
 * The logo, the app icon's llama alone (D161), [size] tall: in the dark theme the icon's own artwork, its outline
 * glowing violet and amber as on its night; in the light theme, where that white glow would vanish, its traced outline
 * in the ink. 56 dp on the first run, 72 dp in an empty chat. Decorative: the words beside it say what it is for.
 */
@Composable
fun Logo(size: Dp, modifier: Modifier = Modifier) {
    val colors = LocalDemoColors.current
    Box(modifier.size(size), contentAlignment = Alignment.Center) {
        // the icon's frame is 108 units with the llama 68 tall in its middle: drawn larger, the llama fills the size
        val frame = Modifier.requiredSize(size * ICON_FRAME / LLAMA_HEIGHT)
        if (colors.isDark) {
            Image(painterResource(R.drawable.logo_llama_glow), contentDescription = null, modifier = frame)
        } else {
            Image(
                painterResource(R.drawable.logo_llama_outline),
                contentDescription = null,
                modifier = frame,
                colorFilter = ColorFilter.tint(colors.ink),
            )
        }
    }
}

/** The adaptive icon's frame, and the llama's height in it, in the icon's units (`ic_launcher_monochrome.xml`). */
private const val ICON_FRAME = 108f

private const val LLAMA_HEIGHT = 68f
