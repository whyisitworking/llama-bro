package com.suhel.llamabro.demo.ui.settings

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.suhel.llamabro.demo.designsystem.foundation.DemoTheme
import com.suhel.llamabro.demo.designsystem.foundation.GlassTheme
import com.suhel.llamabro.demo.designsystem.foundation.GlassTier
import com.suhel.llamabro.demo.designsystem.foundation.LocalGlassTier
import com.suhel.llamabro.demo.designsystem.foundation.ThemeMode
import com.suhel.llamabro.demo.text.english
import com.suhel.llamabro.demo.text.uiText
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Settings › Appearance › Glass: a tab for each kind, its own sliders and reset, and only what this phone draws. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35], qualifiers = "w411dp-h2000dp")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class GlassScreenTest {
    @get:Rule val rule = createComposeRule()

    private val default = GlassTheme.Default
    private var glass by mutableStateOf(default)
    private var kind by mutableStateOf(GlassKind.Buttons)
    private var saved: GlassTheme? = default

    private fun show(tier: GlassTier = GlassTier.Full) {
        rule.setContent {
            CompositionLocalProvider(LocalGlassTier provides tier) {
                DemoTheme(ThemeMode.Light) {
                    GlassContent(
                        glass,
                        kind,
                        { kind = it },
                        onChange = {
                            saved = it
                            glass = it ?: default
                        },
                        onBack = {},
                    )
                }
            }
        }
    }

    private val sliders = SemanticsMatcher("a slider") { SemanticsActions.SetProgress in it.config }

    private fun names(): List<String> =
        rule
            .onAllNodes(SemanticsMatcher("a glass row") { it.tag() in ROWS })
            .fetchSemanticsNodes()
            .map { it.tag().removePrefix("glass_") }

    private fun SemanticsNode.tag() = config.getOrElse(SemanticsProperties.TestTag) { "" }

    private fun values(): List<String> =
        rule.onAllNodes(sliders).fetchSemanticsNodes().map { it.config[SemanticsProperties.StateDescription] }

    private fun move(tag: String, to: Float) {
        rule
            .onNode(sliders and hasAnyAncestor(hasTestTag(tag)))
            .performSemanticsAction(SemanticsActions.SetProgress) { it(to) }
        rule.waitForIdle()
    }

    /** Where a slider's name starts; its end gives way to a longer value. */
    private fun place(name: String) = rule.onNodeWithText(name).getBoundsInRoot().let { it.left to it.top }

    private fun tab(kind: GlassKind) {
        rule.onNodeWithText(uiText(kind.tab).english).performClick()
        rule.waitForIdle()
    }

    @Test fun eachTabHasItsOwnKindsSliders() {
        show()
        val shares =
            mapOf(
                GlassKind.Buttons to listOf("6%", "15%", "10%", "69%"),
                GlassKind.Fields to listOf("9%", "15%", "10%", "69%"),
                GlassKind.Sheets to listOf("63%", "60%", "45%", "44%"),
                GlassKind.Bars to listOf("50%", "35%", "40%"),
            )
        for ((kind, expected) in shares) {
            tab(kind)
            rule.onNodeWithText(uiText(kind.title).english).assertExists()
            assertEquals(kind.name, expected, values())
        }
    }

    /** The bars have no refraction: it is last, so nothing else moves from tab to tab. */
    @Test fun theSlidersEveryKindHasStayWhereTheyAre() {
        show()
        val before = SHARED.map(::place)
        for (kind in GlassKind.entries) {
            tab(kind)
            assertEquals(kind.name, before, SHARED.map(::place))
        }
    }

    @Test fun aSliderSetsItsOwnValueAndNoOther() {
        show()
        move("glass_chip-dispersion", to = 0.5f)
        assertEquals(default.copy(chip = default.chip.copy(dispersion = 0.5f)), glass)
        tab(GlassKind.Fields)
        assertEquals("another kind's isn't changed", "10%", values()[2])
        tab(GlassKind.Bars)
        move("glass_bar-blur", to = 48f)
        assertEquals(48.dp, glass.bar.blur)
        assertEquals(0.5f, glass.chip.dispersion)
    }

    @Test fun aTabsResetIsItsOwnAndNeverMovesAnything() {
        glass = default.copy(panel = default.panel.copy(blur = 20.dp))
        show()
        rule.onNodeWithText("Reset").assertIsNotEnabled()
        val before = place("Blur")
        move("glass_chip-blur", to = 10f)
        rule.onNodeWithText("Reset").assertIsEnabled()
        assertEquals(before, place("Blur"))
        rule.onNodeWithText("Reset").performClick()
        rule.waitForIdle()
        assertEquals("only its own", default.copy(panel = default.panel.copy(blur = 20.dp)), saved)
        rule.onNodeWithText("Reset").assertIsNotEnabled()
        tab(GlassKind.Fields)
        rule.onNodeWithText("Reset").performClick()
        rule.waitForIdle()
        assertNull("nothing left to keep, so a new default applies", saved)
    }

    @Test fun theSampleHasEveryKindAndSaysItIsOne() {
        show()
        rule.onNodeWithText("Sample: press and drag the glass").assertExists()
        rule.onNodeWithText("Field").assertExists()
        rule.onNodeWithText("Sheet").assertExists()
    }

    /**
     * On a tall phone the first colours can start above the sample. The last ones start below the screen and end up
     * over the bar, so they go under the sample on every tab.
     */
    @Test
    @Config(sdk = [35], qualifiers = "w411dp-h915dp")
    fun theColoursScrollUnderTheSampleOnEveryTab() {
        show()
        for (kind in GlassKind.entries) {
            tab(kind)
            val range =
                rule
                    .onNode(SemanticsMatcher.keyIsDefined(SemanticsProperties.VerticalScrollAxisRange))
                    .fetchSemanticsNode()
                    .config[SemanticsProperties.VerticalScrollAxisRange]
            val scroll = with(rule.density) { range.maxValue().toDp() }
            val sample = rule.onNodeWithText("Sample: press and drag the glass").getBoundsInRoot().top
            val colours = rule.onAllNodesWithTag(COLOURS)
            val sets = List(colours.fetchSemanticsNodes().size) { colours[it].getUnclippedBoundsInRoot() }
            val under = sets.any { it.top >= sample && it.bottom - scroll <= sample }
            assertTrue("$kind: from $sets, $scroll past $sample", under)
        }
    }

    @Test fun lighterGlassHasNoSheetsAndSaysSo() {
        show(GlassTier.Light)
        rule.onAllNodesWithText("Sheets").assertCountEquals(0)
        rule.onAllNodesWithText("Sheet").assertCountEquals(0)
        rule.onNodeWithText("This phone draws lighter glass", substring = true).assertExists()
        assertEquals(listOf("chip-blur", "chip-veil", "chip-dispersion", "chip-refraction"), names())
    }

    /** Android 12 blurs a bar and can't split its colours; its other glass is a fill. */
    @Test fun anOlderPhoneHasOnlyTheSlidersThatChangeItsGlass() {
        fun keys(kind: GlassKind, veils: Boolean) = kind.knobs(default, fills = true, veils).map { it.key }
        assertEquals(listOf("chip-bare"), keys(GlassKind.Buttons, veils = false))
        assertEquals(listOf("panel-bare"), keys(GlassKind.Fields, veils = false))
        assertEquals(listOf("bar-blur", "bar-veil"), keys(GlassKind.Bars, veils = false))
        assertEquals("before Android 12", listOf("bar-bare"), keys(GlassKind.Bars, veils = true))
        val solid = GlassKind.Bars.knobs(default, fills = true, veils = true).single()
        assertEquals("Tint amount", uiText(solid.title).english)
        assertEquals(default.copy(bar = default.bar.copy(bareVeil = 0.5f)), solid.set(0.5f))
    }

    private companion object {
        /** The design system's own tag of each set of colours under the sample. */
        const val COLOURS = "ds_glass_colours"

        val SHARED = listOf("Blur", "Tint amount", "Colour split")

        val ROWS: Set<String> =
            listOf("chip", "panel", "sheet", "bar")
                .flatMap { kind ->
                    listOf("blur", "veil", "dispersion", "refraction", "bare").map { "glass_$kind-$it" }
                }.toSet()
    }
}
