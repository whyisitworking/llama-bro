package com.suhel.llamabro.demo.designsystem.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.VectorGroup
import androidx.compose.ui.graphics.vector.VectorPath
import androidx.compose.ui.graphics.vector.toPath
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.vectorResource
import androidx.compose.ui.unit.Dp
import com.suhel.llamabro.demo.designsystem.R
import com.suhel.llamabro.demo.designsystem.foundation.DemoSize
import com.suhel.llamabro.demo.designsystem.foundation.LocalDemoColors

/** The size the app draws the logo at. */
enum class LogoSize(internal val size: Dp) {
    /** An empty chat. */
    Empty(DemoSize.markEmpty),
}

/** The logo at the app's size. */
@Composable
fun Logo(size: LogoSize, modifier: Modifier = Modifier) {
    Logo(size.size, modifier)
}

/**
 * The logo, the app icon's llama alone (D161, D191), [size] tall: the icon's own artwork, its outline glowing violet
 * and amber as on its night; in the light theme, where that white outline would vanish, the icon's traced outline over
 * it in the ink, so the outline is crisp and the glow is inside it. 72 dp in an empty chat. Decorative: the words
 * beside it say what it is for.
 */
@Composable
fun Logo(size: Dp, modifier: Modifier = Modifier) {
    val colors = LocalDemoColors.current
    Box(modifier.size(size), contentAlignment = Alignment.Center) {
        // the icon's frame is 108 units with the llama 68 tall in its middle: drawn larger, the llama fills the size
        val frame = Modifier.requiredSize(size * ICON_FRAME / LLAMA_HEIGHT)
        if (colors.isDark) {
            // the icon's own artwork, its white outline glowing violet and amber as on its night
            Image(painterResource(R.drawable.logo_llama_glow), contentDescription = null, modifier = frame)
        } else {
            LightLogo(frame)
        }
    }
}

/**
 * The light theme's logo (D191): on the light canvas the artwork's white outline vanishes, so the icon's traced outline
 * (its monochrome layer, the same llama in the same frame) is drawn over the artwork in the ink, a hair bolder, which
 * leaves no warm edge showing past it; and the artwork's faintest glow, the haze that spills past the mane, is cut.
 * The outline is crisp and the glow is inside it.
 */
@Composable
private fun LightLogo(modifier: Modifier) {
    val ink = LocalDemoColors.current.ink
    val outline = ImageVector.vectorResource(R.drawable.logo_llama_outline)
    val paths =
        remember(outline) {
            outline.untransformedPaths().map { node ->
                node.pathData.toPath().apply { fillType = node.pathFillType }
            }
        }
    Image(
        painterResource(R.drawable.logo_llama_glow),
        contentDescription = null,
        modifier = modifier,
        colorFilter = ColorFilter.colorMatrix(GLOW_CUT),
    )
    Canvas(modifier) {
        scale(size.width / outline.viewportWidth, pivot = Offset.Zero) {
            for (path in paths) {
                drawPath(path, ink)
                drawPath(path, ink, style = BOLD_STROKE)
            }
        }
    }
}

/**
 * The paths of the vector, at any depth. Drawn as they are, in its viewport, so a group that moves, turns, scales or
 * clips them would be ignored: it fails here instead.
 */
internal fun ImageVector.untransformedPaths(): List<VectorPath> {
    fun VectorGroup.paths(): List<VectorPath> {
        check(
            rotation == 0f && pivotX == 0f && pivotY == 0f && scaleX == 1f && scaleY == 1f &&
                translationX == 0f && translationY == 0f && clipPathData.isEmpty(),
        ) { "the group '$name' transforms its paths, which the logo does not apply" }
        return flatMap { node ->
            when (node) {
                is VectorPath -> listOf(node)
                is VectorGroup -> node.paths()
            }
        }
    }
    return root.paths()
}

/** The ink outline's extra width, in the icon's units (the icon is 108 across): half of it each side of the line. */
private const val INK_BOLD = 0.6f

private val BOLD_STROKE = Stroke(INK_BOLD)

/** Alpha scaled up and cut at a quarter: what glows less than that is haze, and goes; the rest keeps its colour. */
private val GLOW_CUT =
    ColorMatrix(
        floatArrayOf(
            1f,
            0f,
            0f,
            0f,
            0f,
            0f,
            1f,
            0f,
            0f,
            0f,
            0f,
            0f,
            1f,
            0f,
            0f,
            0f,
            0f,
            0f,
            3f,
            -3f * 0.25f * 255f,
        ),
    )

/** The adaptive icon's frame, and the llama's height in it, in the icon's units (`ic_launcher_monochrome.xml`). */
private const val ICON_FRAME = 108f

private const val LLAMA_HEIGHT = 68f
