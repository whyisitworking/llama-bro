package com.suhel.llamabro.demo.designsystem.effects.glass

import android.graphics.RuntimeShader
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SdkSuppress
import com.suhel.llamabro.devicetest.StrictGuardRule
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The glass shaders compile (D177): host tests cannot compile AGSL, and a compile error throws at the shader's
 * construction on Android 13 and later, in the middle of a frame. Run on a device or an emulator.
 */
@RunWith(AndroidJUnit4::class)
@SdkSuppress(minSdkVersion = 33)
class GlassShadersCompileTest {
    @get:Rule(order = Int.MIN_VALUE)
    val strict = StrictGuardRule()

    @Test
    fun theLensCompiles() {
        RuntimeShader(LENS)
    }

    @Test
    fun theProgressiveBlurCompiles() {
        RuntimeShader(PROGRESSIVE_BLUR)
    }
}
