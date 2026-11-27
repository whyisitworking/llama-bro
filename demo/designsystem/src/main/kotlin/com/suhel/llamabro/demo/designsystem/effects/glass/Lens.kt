package com.suhel.llamabro.demo.designsystem.effects.glass

import android.graphics.RuntimeShader
import android.os.Build
import androidx.annotation.RequiresApi
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RenderEffect
import androidx.compose.ui.graphics.asComposeRenderEffect
import androidx.compose.ui.unit.Density
import com.suhel.llamabro.demo.designsystem.foundation.GlassStyle

/**
 * A glass's lens (Android 13 and up): a soft blur, then [LENS] bending and splitting the page toward its rim. The
 * shader is kept; the effect is made afresh for each draw, since it carries the glass's size and style.
 */
@RequiresApi(Build.VERSION_CODES.TIRAMISU)
// no state a composition reads: the shader is a cache, made once and reused
@Stable
internal class Lens {
    private val shader = RuntimeShader(LENS)

    /**
     * The lens over a glass [width] by [height], its edge bending [bend] times the style's refraction (more while
     * pressed, D158); with [light] (a weaker phone, D153), without its own blur pass.
     */
    @Suppress("LongParameterList") // the shader's inputs, all of them
    fun effect(
        width: Float,
        height: Float,
        radius: Float,
        style: GlassStyle,
        bend: Float,
        tint: Color,
        light: Boolean,
        density: Density,
    ): RenderEffect {
        with(density) {
            shader.setFloatUniform("tint", tint.red, tint.green, tint.blue)
            shader.setFloatUniform("veil", style.veil)
            shader.setFloatUniform("size", width, height)
            shader.setFloatUniform("radius", radius)
            shader.setFloatUniform("bezel", minOf(style.bezel.toPx(), radius))
            shader.setFloatUniform("refraction", style.refraction.toPx() * bend)
            shader.setFloatUniform("dispersion", style.dispersion)
            shader.setFloatUniform("dome", style.dome)
            shader.setFloatUniform("vibrancy", style.vibrancy)
            val bent = android.graphics.RenderEffect.createRuntimeShaderEffect(shader, "content")
            val soft = style.blur.toPx()
            if (light || soft < 1f) return bent.asComposeRenderEffect()
            val blur =
                android.graphics.RenderEffect.createBlurEffect(
                    soft,
                    soft,
                    android.graphics.Shader.TileMode.CLAMP,
                )
            return android.graphics.RenderEffect
                .createChainEffect(bent, blur)
                .asComposeRenderEffect()
        }
    }
}
