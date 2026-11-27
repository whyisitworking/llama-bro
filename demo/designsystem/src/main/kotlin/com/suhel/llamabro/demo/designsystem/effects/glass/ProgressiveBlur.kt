package com.suhel.llamabro.demo.designsystem.effects.glass

import android.graphics.RuntimeShader
import android.os.Build
import androidx.annotation.RequiresApi
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.RenderEffect
import androidx.compose.ui.graphics.asComposeRenderEffect
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.unit.Density

/**
 * The progressive blur (Android 13 and up): a separable Gaussian whose radius follows [strength] from the screen's
 * edge, a horizontal pass then a vertical one, each its own runtime shader. Effects are made afresh when the layer's
 * size changes; the shaders are kept.
 */
@RequiresApi(Build.VERSION_CODES.TIRAMISU)
// no state a composition reads: the two shaders are a cache, made once and reused
@Stable
internal class ProgressiveBlur {
    private val across = RuntimeShader(PROGRESSIVE_BLUR)
    private val down = RuntimeShader(PROGRESSIVE_BLUR)

    /** The blur of a bar's layer for [pass], at [density]. */
    fun effect(pass: BarPass, density: Density): RenderEffect {
        val style = pass.style
        val scale = pass.scale
        // the colours split and the veil blends along the vertical pass only, the last: a fringe on every edge across
        // the bar, at a third of the taps, and the tint over the finished blur; the glass on the bar bends there too
        across.setFloatUniform("spread", 0f)
        down.setFloatUniform("spread", with(density) { style.dispersion.toPx() } / scale)
        across.setFloatUniform("veil", 0f)
        down.setFloatUniform("veil", style.veil)
        across.setFloatUniform("fadeOut", 0f)
        // a reduced copy fades into the sharp page where the blur eases out (F185)
        down.setFloatUniform("fadeOut", if (scale > 1f) 1f else 0f)
        across.setFloatUniform("last", 0f)
        down.setFloatUniform("last", 1f)
        val radius = with(density) { style.blur.toPx() } / scale
        val glass = pass.glass.take(MAX_BAR_GLASS)
        val rects = FloatArray(MAX_BAR_GLASS * 4)
        val lenses = FloatArray(MAX_BAR_GLASS * 4)
        val looks = FloatArray(MAX_BAR_GLASS * 4)
        glass.forEachIndexed { i, g ->
            floatArrayOf(g.rect.left, g.rect.top, g.rect.right, g.rect.bottom).copyInto(rects, i * 4)
            floatArrayOf(g.corner, g.bezel, g.refraction, g.dispersion).copyInto(lenses, i * 4)
            floatArrayOf(g.reach, g.veil, g.dome, g.vibrancy).copyInto(looks, i * 4)
        }
        for ((shader, dir) in listOf(across to (1f to 0f), down to (0f to 1f))) {
            shader.setFloatUniform("tint", pass.tint.red, pass.tint.green, pass.tint.blue)
            shader.setFloatUniform("dir", dir.first, dir.second)
            shader.setFloatUniform("size", pass.size.width, pass.size.height)
            shader.setFloatUniform("height", pass.size.height)
            shader.setFloatUniform("fromTop", if (pass.edge == Edge.Top) 1f else 0f)
            shader.setFloatUniform("radius", radius)
            shader.setFloatUniform("hold", style.hold)
            shader.setFloatUniform("easing", style.easing)
            shader.setFloatUniform("count", glass.size.toFloat())
            shader.setFloatUniform("shapeRect", rects)
            shader.setFloatUniform("shapeLens", lenses)
            shader.setFloatUniform("shapeLook", looks)
        }
        val first = android.graphics.RenderEffect.createRuntimeShaderEffect(across, "content")
        val second = android.graphics.RenderEffect.createRuntimeShaderEffect(down, "content")
        return android.graphics.RenderEffect
            .createChainEffect(second, first)
            .asComposeRenderEffect()
    }
}
