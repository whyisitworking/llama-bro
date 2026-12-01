package com.suhel.llamabro.demo.designsystem.foundation

import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontListFontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.font.ResourceFont
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.roundToInt

/**
 * The type roles, role by role, against the verified spec (docs/design/demo-app.md section 8.2; the sizes, line
 * heights and tracking are Material 3's `TypeScaleTokens`), and the rules that keep the scale a scale.
 */
class TypeScaleTest {
    /** Every role, by name. */
    private val allRoles =
        mapOf(
            "displayHero" to DemoType.displayHero,
            "sheetTitle" to DemoType.sheetTitle,
            "screenTitle" to DemoType.screenTitle,
            "title" to DemoType.title,
            "body" to DemoType.body,
            "replyBody" to DemoType.replyBody,
            "replyH1" to DemoType.replyH1,
            "replyH2" to DemoType.replyH2,
            "replyH3" to DemoType.replyH3,
            "replyH4" to DemoType.replyH4,
            "replyH5" to DemoType.replyH5,
            "replyH6" to DemoType.replyH6,
            "bodyMedium" to DemoType.bodyMedium,
            "bodySmall" to DemoType.bodySmall,
            "label" to DemoType.label,
            "labelSmall" to DemoType.labelSmall,
            "code" to DemoType.code,
            "tableHeader" to DemoType.tableHeader,
            "quietLabel" to DemoType.quietLabel,
            "pageBody" to DemoType.pageBody,
            "sidebarTitle" to DemoType.sidebarTitle,
            "rowLine" to DemoType.rowLine,
            "glance" to DemoType.glance,
            "glanceLarge" to DemoType.glanceLarge,
        )

    private data class Spec(val size: Float, val line: Float, val weight: FontWeight, val tracking: Float)

    private val spec =
        mapOf(
            "displayHero" to Spec(28f, 36f, FontWeight.Medium, 0f),
            "sheetTitle" to Spec(22f, 28f, FontWeight.SemiBold, 0f),
            "screenTitle" to Spec(18f, 24f, FontWeight.SemiBold, 0f),
            "title" to Spec(16f, 24f, FontWeight.Medium, 0.2f),
            "body" to Spec(16f, 24f, FontWeight.Normal, 0.5f),
            // a reply's looser line (D125)
            "replyBody" to Spec(17f, 28f, FontWeight.Normal, 0f),
            // a reply's headings (D180, D181): GitHub's ladder on the 17 sp text, every level SemiBold
            "replyH1" to Spec(28f, 36f, FontWeight.SemiBold, 0f),
            "replyH2" to Spec(24f, 32f, FontWeight.SemiBold, 0f),
            "replyH3" to Spec(21f, 28f, FontWeight.SemiBold, 0f),
            "replyH4" to Spec(17f, 28f, FontWeight.SemiBold, 0f),
            "replyH5" to Spec(15f, 24f, FontWeight.SemiBold, 0f),
            "replyH6" to Spec(14f, 20f, FontWeight.SemiBold, 0f),
            "bodyMedium" to Spec(14f, 20f, FontWeight.Normal, 0.2f),
            "bodySmall" to Spec(12f, 16f, FontWeight.Normal, 0.4f),
            "label" to Spec(14f, 20f, FontWeight.Medium, 0.1f),
            "labelSmall" to Spec(12f, 16f, FontWeight.Medium, 0.5f),
            // the Models page's quiet roles (D123), on the weight ladder (D180)
            "quietLabel" to Spec(13f, 20f, FontWeight.Medium, 0f),
            "pageBody" to Spec(13f, 24f, FontWeight.Normal, 0.2f),
            // the sidebar's quiet roles (D126)
            "sidebarTitle" to Spec(22f, 28f, FontWeight.Normal, 0f),
            "rowLine" to Spec(15f, 20f, FontWeight.Medium, 0.1f),
            // the pairing code, read across a desk, and the docked view's speed, across a room
            "glance" to Spec(64f, 72f, FontWeight.SemiBold, 0f),
            "glanceLarge" to Spec(96f, 104f, FontWeight.SemiBold, 0f),
            // a reply's table header (D181)
            "tableHeader" to Spec(16f, 24f, FontWeight.SemiBold, 0.2f),
        )

    @Test
    fun everyRoleIsMaterialsSizeLineHeightWeightAndTracking() {
        for ((name, want) in spec) {
            val style = allRoles.getValue(name)
            assertEquals("$name size", want.size, style.fontSize.value, 0f)
            assertEquals("$name line height", want.line, style.line, 0f)
            assertEquals("$name weight", want.weight, style.fontWeight)
            assertEquals("$name tracking", want.tracking, style.letterSpacing.value, 0f)
        }
    }

    @Test
    fun everyLineHeightIsOnTheFourDpGrid() {
        for ((name, style) in allRoles) {
            assertEquals("$name line height is not a multiple of 4", 0f, style.line % 4f, 0f)
        }
    }

    @Test
    fun noRoleIsSmallerThanTwelve() {
        for ((name, style) in allRoles) assertTrue("$name is below 12 sp", style.fontSize.value >= 12f)
    }

    @Test
    fun onlyTheHeroRolesTheCardsNameTheSidebarsTitleAndTheReplyAndItsHeadingsAreSerif() {
        val sans = DemoType.body.fontFamily
        val serif = allRoles.filter { it.value.fontFamily != sans && it.value.fontFamily != FontFamily.Monospace }
        assertEquals(
            setOf("displayHero", "sheetTitle", "sidebarTitle", "replyBody") +
                setOf("replyH1", "replyH2", "replyH3", "replyH4", "replyH5", "replyH6"),
            serif.keys,
        )
        assertNotEquals(sans, DemoType.displayHero.fontFamily)
        // the sans is the bundled face (D150), not the system's
        assertNotEquals(FontFamily.SansSerif, sans)
        assertEquals(FontFamily.Monospace, DemoType.code.fontFamily)
    }

    @Test
    fun neighbouringRolesDifferInSizeOrWeight() {
        // the audit's finding: 15, 13 and 11 sp were too close to read as levels; a role differs from the next in size
        // by 2 sp or more, or in weight
        val ladder = listOf("body", "bodyMedium", "bodySmall").map { allRoles.getValue(it) }
        for ((a, b) in ladder.zipWithNext()) assertTrue(a.fontSize.value - b.fontSize.value >= 2f)
        assertNotEquals(DemoType.bodyMedium.fontWeight, DemoType.label.fontWeight)
        assertNotEquals(DemoType.bodySmall.fontWeight, DemoType.labelSmall.fontWeight)
    }

    @Test
    fun glanceLargeIsTheLargestRole() {
        val others = allRoles.filterKeys { it != "glanceLarge" }.values
        assertTrue(others.all { it.fontSize.value < DemoType.glanceLarge.fontSize.value })
        assertEquals(DemoType.body.fontFamily, DemoType.glanceLarge.fontFamily)
    }

    @Test
    fun aReplysHeadingsStepDownAndNoneIsPastSemiBold() {
        // D181: each level smaller than the one above; D180: light on dark reads heavy, so 600 at most
        val ladder =
            listOf(
                "replyH1",
                "replyH2",
                "replyH3",
                "replyH4",
                "replyH5",
                "replyH6",
            ).map { allRoles.getValue(it) }
        for ((a, b) in ladder.zipWithNext()) {
            assertTrue("${a.fontSize} then ${b.fontSize}", b.fontSize.value < a.fontSize.value)
        }
        for (style in ladder) assertTrue(style.fontWeight!!.weight <= FontWeight.SemiBold.weight)
        // H4 is the text's own size, told from it by weight
        assertEquals(DemoType.replyBody.fontSize, DemoType.replyH4.fontSize)
        assertTrue(DemoType.replyH4.fontWeight!!.weight > DemoType.replyBody.fontWeight!!.weight)
    }

    @Test
    fun everyWeightARoleUsesHasItsOwnFontEntry() {
        // a weight with no entry in its family is a synthesised bold; the ladder is 400, 500, 600 (D180)
        val ladder = listOf(FontWeight.Normal, FontWeight.Medium, FontWeight.SemiBold)
        assertEquals(ladder, SansWeights)
        assertEquals(ladder, SerifWeights)
        for ((name, style) in allRoles) {
            if (style.fontFamily == FontFamily.Monospace) continue
            val fonts = (style.fontFamily as FontListFontFamily).fonts
            assertTrue(
                "$name weight ${style.fontWeight} has no font entry",
                style.fontWeight in fonts.map { it.weight },
            )
            val entry = fonts.single { it.weight == style.fontWeight } as ResourceFont
            val wght = entry.variationSettings.settings.single { it.axisName == "wght" }
            assertEquals(
                "$name's entry sets its own weight axis",
                style.fontWeight!!.weight.toFloat(),
                wght.toVariationValue(null),
                0f,
            )
        }
    }

    /** The line height in sp at the role's own size, to a hundredth: a relative one is a share of the size. */
    private val TextStyle.line: Float
        get() =
            if (lineHeight.isEm) (lineHeight.value * fontSize.value * 100).roundToInt() / 100f else lineHeight.value
}
