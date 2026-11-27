package com.suhel.llamabro.demo.designsystem.foundation

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Shapes
import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The spacing steps and the corner scale of the verified spec (docs/design/demo-app.md, sections 8.3 and 8.5). */
class SpacingAndShapesTest {
    @Test
    fun theStepsAreTheSpecsAndGrowInOrder() {
        val steps =
            listOf(
                DemoSpacing.inline,
                DemoSpacing.block,
                DemoSpacing.compact,
                DemoSpacing.item,
                DemoSpacing.section,
                DemoSpacing.hero,
            )
        assertEquals(listOf(4.dp, 8.dp, 12.dp, 16.dp, 24.dp, 32.dp), steps)
        assertEquals(0.dp, DemoSpacing.none)
        assertEquals(16.dp, DemoSpacing.gutter)
    }

    @Test
    fun everyStepIsOnTheFourDpGrid() {
        val all =
            listOf(
                DemoSpacing.none,
                DemoSpacing.inline,
                DemoSpacing.block,
                DemoSpacing.compact,
                DemoSpacing.item,
                DemoSpacing.section,
                DemoSpacing.hero,
                DemoSpacing.gutter,
            )
        for (step in all) assertTrue("$step is off the 4 dp grid", step.value % 4f == 0f)
    }

    @Test
    fun theGapAroundAGroupIsLargerThanTheGapInsideIt() {
        assertTrue(DemoSpacing.section > DemoSpacing.item)
        assertTrue(DemoSpacing.item > DemoSpacing.compact)
        assertTrue(DemoSpacing.compact > DemoSpacing.block)
        assertTrue(DemoSpacing.item > DemoSpacing.block)
        assertTrue(DemoSpacing.block > DemoSpacing.inline)
    }

    @Test
    fun cornersAreMaterialsScale() {
        assertEquals(RoundedCornerShape(12.dp), DemoShapes.card)
        assertEquals(RoundedCornerShape(8.dp), DemoShapes.chip)
        assertEquals(RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp), DemoShapes.sheet)
        assertEquals(RoundedCornerShape(28.dp), DemoShapes.composer)
    }

    @Test
    fun everyShapeIsBuiltFromTheRadiusScale() =
        with(DemoShapes) {
            assertEquals(RoundedCornerShape(radiusExtraSmall), inlineCode)
            assertEquals(RoundedCornerShape(radiusSmall), chip)
            assertEquals(RoundedCornerShape(radiusSmall), codeBlock)
            assertEquals(RoundedCornerShape(radiusMedium), card)
            assertEquals(RoundedCornerShape(radiusLarge), row)
            assertEquals(RoundedCornerShape(radiusLarge), fab)
            assertEquals(RoundedCornerShape(topStart = radiusExtraLarge, topEnd = radiusExtraLarge), sheet)
            assertEquals(RoundedCornerShape(radiusExtraLarge), composer)
            assertEquals(RoundedCornerShape(radiusBubble, radiusBubble, radiusTail, radiusBubble), userBubble)
            assertEquals(RoundedCornerShape(radiusBubble, radiusBubble, radiusBubble, radiusTail), modelBubble)
            assertEquals(
                Shapes(
                    extraSmall = chip,
                    small = chip,
                    medium = card,
                    large = RoundedCornerShape(radiusLarge),
                    extraLarge = RoundedCornerShape(radiusExtraLarge),
                ),
                material,
            )
        }

    @Test
    fun theRadiusScaleGrowsInOrder() =
        with(DemoShapes) {
            val scale = listOf(radiusExtraSmall, radiusSmall, radiusMedium, radiusLarge, radiusBubble, radiusExtraLarge)
            assertEquals(listOf(4.dp, 8.dp, 12.dp, 16.dp, 20.dp, 28.dp), scale)
            assertEquals(scale.sortedBy { it.value }, scale)
            assertEquals(6.dp, radiusTail)
            assertTrue(radiusTail < radiusBubble)
        }

    @Test
    fun theShadowsAndOpacitiesAreTheOnesTheComponentsHadBefore() {
        assertEquals(2.dp, DemoElevation.soft.elevation)
        assertEquals(0.05f, DemoElevation.soft.lightAlpha, 0f)
        assertEquals(6.dp, DemoElevation.composer.elevation)
        assertEquals(0.08f, DemoElevation.composer.lightAlpha, 0f)
        assertEquals(0.18f, DemoElevation.fab.lightAlpha, 0f)
        assertEquals(0.05f, DemoElevation.drawer.lightAlpha, 0f)
        assertEquals(0.35f, DemoElevation.DARK_ALPHA, 0f)
        assertEquals(0.38f, DemoAlpha.DISABLED, 0f)
        assertEquals(0.30f, DemoAlpha.SCRIM_LIGHT, 0f)
        assertEquals(0.50f, DemoAlpha.SCRIM_DARK, 0f)
        assertEquals(0.60f, DemoAlpha.PHOTO_SCRIM, 0f)
    }
}
