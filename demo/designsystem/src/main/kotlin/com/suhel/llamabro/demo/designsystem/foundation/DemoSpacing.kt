package com.suhel.llamabro.demo.designsystem.foundation

import androidx.compose.ui.unit.dp

/**
 * The one spacing scale of the design system (docs/design/demo-app.md, section 8.3, D179): Material's 4 dp and 8 dp
 * grid, one name per use. The gap *around* a group is larger than the gap *inside* it, so a reader sees what belongs
 * together: [inline] inside one unit, [block] between the blocks of a unit, [item] between units, [section] between
 * sections and between turns, [hero] around a hero. A screen names one of these and never a number (lint fails a dp
 * literal outside this package); the layout primitives take a [androidx.compose.ui.unit.Dp] from here. [gutter] is the
 * edge of every screen and sheet, not a gap: the layout primitives apply it, so a screen never does.
 */
object DemoSpacing {
    /** No gap: the rows of one list that carry their own height. */
    val none = 0.dp

    /** Inside one unit: a title and its subtitle, a message and its meta line, a label and its field. */
    val inline = 4.dp

    /** Between the blocks of one unit: a reply's paragraph, list and code block; the cards of one list. */
    val block = 8.dp

    /**
     * Material's step between [block] and [item]: the padding inside a bubble, a list row and a dialog's button row,
     * where [item] would make a short line look loose; and between the model rows of the Models page, apart enough to
     * read as one each (D123).
     */
    val compact = 12.dp

    /** Between units: two replies of one speaker, a card's inner padding, the parts of a row. */
    val item = 16.dp

    /** Between sections and between turns (the question and its answer). */
    val section = 24.dp

    /** Around a hero or an empty state. */
    val hero = 32.dp

    /** The left and right edge of every screen, sheet, composer and banner. */
    val gutter = 16.dp

    /**
     * How far from the edge a text item ends: a row's text action (its [item] inset and the button's own [block]), a
     * label's note, a label's or a notice's link. Filled shapes, pill buttons, end on the [item] inset instead (D218).
     */
    val textEdge = item + block

    /**
     * Where the text of a row that leads with a 24 dp glyph starts: the row's [item] inset, the glyph, and [item] after
     * it. A divider under such rows, and a question that takes the row's place, start here (D218).
     */
    val textStart = item + DemoSize.icon + item
}
