package com.suhel.llamabro.demo.designsystem.foundation

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Shapes
import androidx.compose.ui.unit.dp

/**
 * The shapes of the design system (docs/design/demo-app.md, section 8.5, D179): Material's corner scale, and every
 * shape below is built from it, so no component names a radius of its own. A sheet is rounded 28 dp on top, a card
 * 12 dp, a chip 8 dp; buttons and the search field are full pills. The message bubble and the composer have no
 * Material counterpart and are chosen: [radiusBubble] and [radiusExtraLarge].
 */
object DemoShapes {
    /** Inline code's corner. */
    val radiusExtraSmall = 4.dp

    /** A chip, a segment, a code block. */
    val radiusSmall = 8.dp

    /** A card, a table's frame, a thumbnail. */
    val radiusMedium = 12.dp

    /** A model row, the floating action button. */
    val radiusLarge = 16.dp

    /** A message bubble. */
    val radiusBubble = 20.dp

    /** A sheet's top corners, the composer and Material's extra large; also for what draws them without a shape. */
    val radiusExtraLarge = 28.dp

    /** The bubble's tail corner. */
    val radiusTail = 6.dp

    /** A run of inline code in a reply. */
    val inlineCode = RoundedCornerShape(radiusExtraSmall)

    val card = RoundedCornerShape(radiusMedium)

    /** A model row (D123): a step rounder than a card, as the "ultra subtle" design draws it. */
    val row = RoundedCornerShape(radiusLarge)

    /** A sheet's top corners; what draws it without a shape (its glass, D176) uses [radiusExtraLarge]. */
    val sheet = RoundedCornerShape(topStart = radiusExtraLarge, topEnd = radiusExtraLarge)
    val chip = RoundedCornerShape(radiusSmall)

    /** A reply's code block (GitHub's 6 dp, adapted to the scale). */
    val codeBlock = RoundedCornerShape(radiusSmall)

    /** The composer; what draws it without a shape (its glass, D148) uses [radiusExtraLarge]. */
    val composer = RoundedCornerShape(radiusExtraLarge)

    /** The floating action button (Material's Large corner); what draws it without a shape uses [radiusLarge]. */
    val fab = RoundedCornerShape(radiusLarge)

    /** The user's bubble: the tail corner is bottom end. */
    val userBubble =
        RoundedCornerShape(
            topStart = radiusBubble,
            topEnd = radiusBubble,
            bottomEnd = radiusTail,
            bottomStart = radiusBubble,
        )

    /** The model's bubble in the chat list layout: the tail corner is bottom start. */
    val modelBubble =
        RoundedCornerShape(
            topStart = radiusBubble,
            topEnd = radiusBubble,
            bottomEnd = radiusBubble,
            bottomStart = radiusTail,
        )

    /**
     * Material's roles. `extraLarge` (dialogs, among others) is rounded on every corner with the sheet's 28 dp, so a
     * dialog keeps its bottom corners; the app's sheets use [sheet] through `DemoSheet`.
     */
    internal val material =
        Shapes(
            extraSmall = chip,
            small = chip,
            medium = card,
            large = RoundedCornerShape(radiusLarge),
            extraLarge = RoundedCornerShape(radiusExtraLarge),
        )
}
