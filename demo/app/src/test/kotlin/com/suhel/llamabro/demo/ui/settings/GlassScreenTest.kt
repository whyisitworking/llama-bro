package com.suhel.llamabro.demo.ui.settings

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.SemanticsPropertyKey
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.suhel.llamabro.demo.designsystem.foundation.DemoTheme
import com.suhel.llamabro.demo.designsystem.foundation.GlassTheme
import com.suhel.llamabro.demo.designsystem.foundation.GlassTier
import com.suhel.llamabro.demo.designsystem.foundation.LocalGlassTier
import com.suhel.llamabro.demo.designsystem.foundation.ThemeMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Settings › Appearance › Glass: what shows most up front, every other value in the fold, and no value changed. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35], qualifiers = "w411dp-h12000dp")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class GlassScreenTest {
    @get:Rule val rule = createComposeRule()

    private var glass by mutableStateOf(GlassTheme.Default)

    private fun show(onCopy: (() -> Unit)? = null) {
        var advanced by mutableStateOf(false)
        rule.setContent {
            CompositionLocalProvider(LocalGlassTier provides GlassTier.Full) {
                DemoTheme(ThemeMode.Light) {
                    GlassContent(
                        glass,
                        advanced,
                        { advanced = it },
                        onChange = { glass = it ?: GlassTheme.Default },
                        onCopy = onCopy,
                        onBack = {},
                    )
                }
            }
        }
    }

    private val sliders = SemanticsMatcher("a slider") { SemanticsActions.SetProgress in it.config }

    private fun tags(): Set<String> =
        rule
            .onAllNodes(SemanticsMatcher("a glass row") { it.tag()?.startsWith("glass_") == true }, true)
            .fetchSemanticsNodes()
            .mapNotNull { it.tag()?.removePrefix("glass_") }
            .toSet() - setOf("settings", "advanced", "merged")

    private fun SemanticsNode.tag() = config.getOrElse(SemanticsProperties.TestTag) { "" }

    @Test fun theDetailIsInTheFold() {
        show()
        val shown = tags()
        for (detail in listOf("chip-dome", "chip-vibrancy", "panel-bezel", "sheet-rim", "bar-fade", "press-bend")) {
            assertTrue(detail, detail !in shown)
        }
        rule.onNodeWithTag("glass_advanced").assert(hasAction(SemanticsActions.Expand)).performClick()
        rule.onNodeWithTag("glass_advanced").assert(hasAction(SemanticsActions.Collapse))
        assertEquals(EVERY_VALUE, tags())
        rule.onAllNodesWithText("Domed middle").assertCountEquals(KINDS)
        rule.onAllNodesWithText("Vibrancy").assertCountEquals(KINDS)
    }

    private fun hasAction(key: SemanticsPropertyKey<*>) = SemanticsMatcher("has ${key.name}") { key in it.config }

    @Test fun noNameIsJargonAndNoValueARawUnit() {
        show()
        rule.onNodeWithTag("glass_advanced").performClick()
        for (word in listOf("refraction", "dispersion", "colour split", "lens", " dp")) {
            rule.onAllNodesWithText(word, substring = true, ignoreCase = true).assertCountEquals(0)
        }
        val values =
            rule.onAllNodes(sliders).fetchSemanticsNodes().map { it.config[SemanticsProperties.StateDescription] }
        assertTrue(values.toString(), values.all { Regex("""\d+%|\d+(\.\d+)?""").matches(it) })
    }

    @Test fun aSliderSetsItsOwnValueAndNoOther() {
        show()
        rule.onNodeWithTag("glass_advanced").performClick()
        rule.onNodeWithTag("glass_chip-dome").performScrollTo()
        rule
            .onNode(
                sliders and
                    hasAnyAncestor(hasTestTag("glass_chip-dome")),
            ).performSemanticsAction(SemanticsActions.SetProgress) { it(0.5f) }
        rule.waitForIdle()
        val default = GlassTheme.Default
        assertEquals(default.copy(chip = default.chip.copy(dome = 0.5f)), glass)
    }

    @Test fun withoutCopyThereIsNoCopyRow() {
        show(onCopy = null)
        rule.onAllNodesWithText("Copy values").assertCountEquals(0)
        rule.onNodeWithText("Reset to defaults").assertExists()
    }

    @Test fun copyIsThereWhenOffered() {
        var copies = 0
        show(onCopy = { copies++ })
        rule.onNodeWithText("Copy values").performClick()
        assertEquals(1, copies)
    }

    @Test fun theSampleSaysItIsOne() {
        show()
        rule.onNodeWithText("Sample: press and drag the glass").assertExists()
        rule.onNodeWithText("Sample panel").assertExists()
    }

    private companion object {
        /** Chips, panels and sheets. */
        const val KINDS = 3

        val EVERY_VALUE: Set<String> =
            listOf("chip", "panel", "sheet")
                .flatMap { kind ->
                    listOf("bezel", "refraction", "dispersion", "blur", "veil", "dome", "vibrancy", "rim-light", "rim")
                        .map { "$kind-$it" }
                }.toSet() +
                listOf("blur", "dispersion", "veil", "fade", "hold", "softness").map { "bar-$it" } +
                listOf("swell", "light", "reach", "bend", "pull", "stretch", "resistance").map { "press-$it" }
    }
}
