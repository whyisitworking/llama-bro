package com.suhel.llamabro.demo.designsystem.patterns.voice

import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.graphicsLayer
import com.suhel.llamabro.demo.designsystem.components.Logo
import com.suhel.llamabro.demo.designsystem.foundation.DemoBrand
import com.suhel.llamabro.demo.designsystem.foundation.DemoMotion
import com.suhel.llamabro.demo.designsystem.foundation.DemoSize
import com.suhel.llamabro.demo.designsystem.foundation.Untranslated
import com.suhel.llamabro.demo.designsystem.foundation.animationsDisabled

/**
 * The logo at the voice view's size (D100, D161, D191), alive with the conversation: still while the [phase] is
 * [VoicePhase.Idle] (muted reads as not hearing from the logo alone); while [VoicePhase.Listening] it swells with the
 * voice's [level] (0 to 1) and a warm glow behind it brightens with it; while [VoicePhase.Thinking], or
 * [VoicePhase.Opening] as the model loads, that glow breathes; while [VoicePhase.Speaking] it moves with the reply's
 * [level]. With animations off it holds still in every phase, and the screen's state line carries the meaning.
 */
@Composable
internal fun VoiceLogo(phase: VoicePhase, level: Float, modifier: Modifier = Modifier) {
    val still = animationsDisabled()
    val clamped = level.coerceIn(0f, 1f)
    val swell =
        when {
            still -> 0f
            phase == VoicePhase.Listening -> LISTEN_SWELL * clamped
            phase == VoicePhase.Speaking -> SPEAK_SWELL * clamped
            else -> 0f
        }
    val scale by animateFloatAsState(
        1f + swell,
        tween(DemoMotion.SWAP_MILLIS, easing = DemoMotion.standard),
        label = "logo",
    )

    // listening, the glow follows the voice, eased so it swells and fades rather than flickering with each sample
    @Untranslated("an animation's label, for Android Studio's tools")
    val heard by animateFloatAsState(
        if (phase == VoicePhase.Listening && !still) LISTEN_GLOW_FLOOR + (1f - LISTEN_GLOW_FLOOR) * clamped else 0f,
        tween(DemoMotion.STANDARD_MILLIS, easing = DemoMotion.standard),
        label = "logo heard",
    )
    val breathing = (phase == VoicePhase.Thinking || phase == VoicePhase.Opening) && !still
    val breath =
        if (breathing) {
            rememberInfiniteTransition(label = LOGO_GLOW)
                .animateFloat(
                    0f,
                    1f,
                    infiniteRepeatable(
                        tween(DemoMotion.LOGO_BREATH_MILLIS / 2, easing = DemoMotion.standard),
                        RepeatMode.Reverse,
                    ),
                    label = LOGO_GLOW_STRENGTH,
                ).value
        } else {
            0f
        }
    val glow = maxOf(heard, breath)
    val size = DemoSize.logoVoice
    Box(modifier.size(size), contentAlignment = Alignment.Center) {
        if (glow > 0f) {
            Canvas(Modifier.fillMaxSize()) {
                val warm = DemoBrand.amber.copy(alpha = GLOW_ALPHA * glow)
                drawCircle(Brush.radialGradient(listOf(warm, warm.copy(alpha = 0f))))
            }
        }
        Logo(
            size,
            Modifier.graphicsLayer {
                scaleX = scale
                scaleY = scale
            },
        )
    }
}

private const val LISTEN_SWELL = 0.09f

private const val SPEAK_SWELL = 0.06f

/** How strong the listening glow is in silence, as a share of its fullest: it shows the logo hears, voice or none. */
private const val LISTEN_GLOW_FLOOR = 0.3f

/** How bright the glow behind the logo, listening or thinking, is at its fullest. */
private const val GLOW_ALPHA = 0.35f

@Untranslated("an animation's label, for Android Studio's tools")
private const val LOGO_GLOW = "logo glow"

@Untranslated("an animation's label, for Android Studio's tools")
private const val LOGO_GLOW_STRENGTH = "logo glow strength"
