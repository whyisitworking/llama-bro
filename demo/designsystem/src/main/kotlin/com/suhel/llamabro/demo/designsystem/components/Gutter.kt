package com.suhel.llamabro.demo.designsystem.components

import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.SemanticsPropertyKey
import androidx.compose.ui.semantics.semantics

/**
 * Marks the area a layout primitive keeps inside the gutter. A test walks the screens and sheets and asserts that every
 * marked area starts 16 dp from the left edge and ends 16 dp from the right, so a screen that strayed from the
 * gutter fails there and not in a reviewer's eye.
 */
val DsGutterKey = SemanticsPropertyKey<Boolean>("DsGutter")

/**
 * Marks the box the gutter is measured from: the screen's or the sheet's own edge, which on a tablet is not the
 * window's.
 */
val DsGutterContainerKey = SemanticsPropertyKey<Boolean>("DsGutterContainer")

/** Puts the [DsGutterKey] mark on this area; an inner node of the primitive, inside its padding. */
internal fun Modifier.gutterEdge(): Modifier = semantics { this[DsGutterKey] = true }

/** Puts the [DsGutterContainerKey] mark on this box; the outer node of the primitive, whose padding is the gutter. */
internal fun Modifier.gutterContainer(): Modifier = semantics { this[DsGutterContainerKey] = true }
