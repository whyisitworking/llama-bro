package com.suhel.llamabro.demo.designsystem.samples

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.Density
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.ParameterizedRobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Every group of the gallery, in light and dark, at the normal text size and at twice it. */
@RunWith(ParameterizedRobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w360dp-h2400dp-xhdpi")
class SampleGroupsTest(private val golden: String) {
    @get:Rule
    val rule = createComposeRule()

    private val group = SampleGroups.single { it.golden == golden }

    @Test fun normalText() = rule.captureLightAndDark(golden, content = group.content)

    @Test fun largeText() =
        rule.captureLightAndDark("$golden-LargeFont") {
            val density = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(density.density, 2f)) { group.content() }
        }

    companion object {
        @JvmStatic
        @ParameterizedRobolectricTestRunner.Parameters(name = "{0}")
        fun goldens(): List<Array<Any>> = SampleGroups.mapNotNull { it.golden }.map { arrayOf(it) }
    }
}
