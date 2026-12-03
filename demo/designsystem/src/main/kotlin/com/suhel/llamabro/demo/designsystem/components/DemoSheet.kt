package com.suhel.llamabro.demo.designsystem.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SheetState
import androidx.compose.material3.SheetValue
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTagsAsResourceId
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import com.suhel.llamabro.demo.designsystem.R
import com.suhel.llamabro.demo.designsystem.effects.glass.Backdrop
import com.suhel.llamabro.demo.designsystem.effects.glass.LocalWindowBackdrop
import com.suhel.llamabro.demo.designsystem.effects.glass.SheetsAreGlass
import com.suhel.llamabro.demo.designsystem.effects.glass.glass
import com.suhel.llamabro.demo.designsystem.foundation.DemoMotion
import com.suhel.llamabro.demo.designsystem.foundation.DemoShapes
import com.suhel.llamabro.demo.designsystem.foundation.DemoSize
import com.suhel.llamabro.demo.designsystem.foundation.GlassStyle
import com.suhel.llamabro.demo.designsystem.foundation.GlassTier
import com.suhel.llamabro.demo.designsystem.foundation.LocalDemoColors
import com.suhel.llamabro.demo.designsystem.foundation.LocalGlass
import com.suhel.llamabro.demo.designsystem.foundation.scrim
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/**
 * The app's bottom sheet: Material's modal sheet with the grab handle, 28 dp top corners, the surface colour and the
 * design's scrim, opened fully. The sheet owns the gutter: its parts are [DemoSpacing.item] apart on the 16 dp edge
 * and a part never pads itself to reach it. Plain cards inside sit on the canvas colour. An action that closes the
 * sheet goes through [state]'s [DemoSheetState.hideThenDismiss], so the sheet slides down first. The scrim's shade
 * follows the sheet's own position, so it is still there while the sheet slides away, not gone before the sheet is.
 * Content taller than the window scrolls: a part never scrolls itself.
 *
 * Over the window's page ([LocalWindowBackdrop]) the sheet is glass (D176) in the glass's sheet style, from Android
 * 13 on a [GlassTier.Full] phone; elsewhere it is the plain surface: a fill instead of a lens would show the page
 * sharp through the sheet's text, and a Light phone spares the passes over half its screen.
 *
 * An [expandable] sheet (a model's card, with its page) has one owner of its height (D119): it opens at
 * [DemoSize.sheetCompactHeight] (or its full height, if less, so it never reaches under the status bar) from its
 * first frame, so it rises straight to its top and content that lands later scrolls in room already there. A scroll of
 * its page starts it growing to the status bar's edge over [DemoMotion.ENTER_MILLIS], never in one frame, and a finger
 * on the page takes the growth over and the height follows it. At full the sheet's own gestures (the page, the handle,
 * the foot) are the only ones: Material's are off, so a drag anywhere on the sheet pulls it down to the compact height
 * first, and only a drag from compact closes it (D186). [pinned] (its action) sits in a [DemoSize.sheetFoot] foot
 * outside the scroll, in either height.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun DemoSheet(
    onDismissRequest: () -> Unit,
    modifier: Modifier = Modifier,
    expandable: Boolean = false,
    pinned: (@Composable ColumnScope.() -> Unit)? = null,
    state: DemoSheetState = rememberDemoSheetState(),
    content: @Composable ColumnScope.() -> Unit,
) {
    val colors = LocalDemoColors.current
    val sheetState = state.sheet
    // a plain sheet whose content grows after it opens (a chat menu: a line becomes a list) was found parked at its
    // first, short height with the new content cut off below the screen (F118): whenever its content's height changes,
    // expand again to the new height. An expandable sheet never does: its height has one owner, ExpandableBody
    var contentHeight by remember { mutableIntStateOf(0) }
    // once it has been seen, a sheet going or gone is the person's to close: it is never brought back (F215)
    var shown by remember { mutableStateOf(false) }
    LaunchedEffect(sheetState) {
        snapshotFlow { sheetState.isVisible }.first { it }
        shown = true
    }
    LaunchedEffect(contentHeight) {
        if (contentHeight > 0) {
            withFrameNanos { } // let the sheet register the new height first, also while it is still opening
            val goingHidden = sheetState.targetValue == SheetValue.Hidden
            if (reexpands(goingHidden, sheetState.isVisible, shown)) sheetState.expand()
        }
    }
    val scope = rememberCoroutineScope()
    val window = LocalWindowInfo.current.containerSize
    val scrim = colors.scrim
    val glass = sheetGlass()
    val stops = if (expandable) rememberSheetStops() else null
    ModalBottomSheet(
        onDismissRequest = onDismissRequest,
        modifier =
            modifier.drawBehind {
                // drawn before the sheet's clip, so it covers the window behind the sheet; Material's own scrim fades
                // on a clock of its own and was gone while the sheet was still sliding down
                val offset = runCatching { sheetState.requireOffset() }.getOrNull() ?: return@drawBehind
                val shade = scrimShade(offset, size.height, window.height.toFloat())
                drawRect(
                    scrim,
                    topLeft = Offset(-(window.width - size.width) / 2f, 0f),
                    size = Size(window.width.toFloat(), window.height.toFloat()),
                    alpha = shade,
                )
            },
        sheetState = sheetState,
        // at full the sheet's own stops take every gesture, wherever on the sheet it starts; at compact Material's
        // drag dismisses as before
        sheetGesturesEnabled = stops?.full?.value != true,
        shape = DemoShapes.sheet,
        containerColor = if (glass != null) Color.Transparent else colors.surface,
        contentColor = colors.ink,
        tonalElevation = 0.dp,
        // the scrim is drawn above, from the sheet's position; Material's still takes the tap that closes the sheet
        scrimColor = Color.Transparent,
        // Material's handle carries a tooltip and takes focus whenever the sheet opens without touch; the sheet draws
        // its own
        dragHandle = null,
        // no sheet takes the top inset: Material pads its content by the status bar less the sheet's offset
        // (`consumeWindowInsets(top = offset)`), so a sheet that reached the status bar changed its own height with
        // every pixel it moved, and its anchors with it. An expandable sheet's first height came out a status bar too
        // tall and dropped a frame later; a tall plain one shook under a drag (F216). Each is capped at the status
        // bar's edge instead ([fullBodyPx])
        contentWindowInsets = { WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom) },
    ) {
        // the sheet's window is its own: the app root's tags-as-ids don't reach it, so the benchmarks couldn't find a
        // part of the sheet by its tag
        Box(Modifier.semantics { testTagsAsResourceId = true }) {
            if (glass != null) SheetGlass(glass.first, glass.second, Modifier.matchParentSize())
            // at full, the drag that returns the sheet to compact is on the whole sheet: the page's scroll takes its
            // own drags first, so this one gets what is left, the handle's row and its sides, the foot, the padding
            Column(if (stops != null) Modifier.sheetDrag(stops) else Modifier) {
                GrabHandle(
                    Modifier.align(Alignment.CenterHorizontally),
                    onDismiss = { scope.launch { state.hideThenDismiss(onDismissRequest) } },
                )
                if (stops != null) {
                    ExpandableBody(content, pinned, stops)
                } else {
                    val fullPx = sheetHeights().fullPx
                    SheetBody(
                        content,
                        Modifier.heightIn(max = with(LocalDensity.current) { fullPx.toDp() }),
                        pinned = pinned,
                        scrolls = true,
                        onContentHeight = { contentHeight = it },
                    )
                }
            }
        }
    }
}

/**
 * Whether a plain sheet whose content changed height expands to it (F118): while it opens or stays open, and before it
 * has first been seen; never once a sheet that has been seen is going or gone ([goingHidden] and not [visible]), or
 * the expand would win the race with the dismissal and the sheet would come back up by itself (F215).
 */
internal fun reexpands(goingHidden: Boolean, visible: Boolean, shown: Boolean): Boolean =
    !goingHidden || (!visible && !shown)

/** The page a sheet's glass is drawn over and its style (D176), or null where the sheet is the plain surface. */
@Composable
private fun sheetGlass(): Pair<Backdrop, GlassStyle>? {
    val backdrop = LocalWindowBackdrop.current ?: return null
    if (backdrop.page == null || !SheetsAreGlass) return null
    return backdrop to LocalGlass.current.sheet
}

/**
 * A sheet's glass (D176): a lens over [backdrop]'s page, rounded as the sheet's top. Its bottom corners lie a corner's
 * height below the sheet, where the sheet's clip cuts them off, so the glass meets the screen's bottom square. It
 * doesn't answer a finger: a surface to work on, not a thing to press, and a chip's swell would push its edge out of
 * the sheet's clip.
 */
@Composable
private fun SheetGlass(backdrop: Backdrop, style: GlassStyle, modifier: Modifier = Modifier) {
    Box(
        modifier
            .layout { measurable, constraints ->
                val below = DemoShapes.radiusExtraLarge.roundToPx()
                val grown = measurable.measure(Constraints.fixed(constraints.maxWidth, constraints.maxHeight + below))
                layout(constraints.maxWidth, constraints.maxHeight) { grown.place(0, 0) }
            }.glass(backdrop, style, DemoShapes.radiusExtraLarge, answersTouch = false),
    )
}

/**
 * How much of the scrim shows for a sheet whose top is at [offset] in a window [windowHeight] tall, the sheet being
 * [sheetHeight] tall: all of it once the sheet is wholly up, none once it is wholly down, in between in proportion.
 */
internal fun scrimShade(offset: Float, sheetHeight: Float, windowHeight: Float): Float =
    if (sheetHeight <= 0f) 0f else ((windowHeight - offset) / sheetHeight).coerceIn(0f, 1f)

/** A [DemoSheet]'s state, for the actions that close it. */
@OptIn(ExperimentalMaterial3Api::class)
@Stable
class DemoSheetState internal constructor(internal val sheet: SheetState) {
    /** Whether the sheet is on screen (also while it slides). */
    val isVisible: Boolean get() = sheet.isVisible

    /** Brings a sheet that is sliding away back up, as a drag that catches it does. */
    suspend fun expand() = sheet.expand()

    /**
     * Slides the sheet down, then calls [onDismiss], as a swipe or the scrim does; an action that dismissed at once
     * made the sheet vanish. A drag that catches the sheet on its way down keeps it open.
     */
    suspend fun hideThenDismiss(onDismiss: () -> Unit) {
        try {
            sheet.hide()
        } finally {
            if (!sheet.isVisible) onDismiss()
        }
    }
}

/** A [DemoSheetState] that opens fully, as every [DemoSheet] does. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun rememberDemoSheetState(): DemoSheetState {
    val sheet = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    return remember(sheet) { DemoSheetState(sheet) }
}

/**
 * The sheet's handle: Material's 32 x 4 dp bar centred in a 48 dp box with a label; tapped, it closes the sheet, as
 * Material's does. It shows no tooltip, and takes focus only from a keyboard, ringed in the accent then: a sheet
 * opened without touch focused it, with a tooltip and a grey box. [onDismiss] null draws it inert
 * (previews).
 */
@Composable
internal fun GrabHandle(modifier: Modifier = Modifier, onDismiss: (() -> Unit)? = null) {
    val colors = LocalDemoColors.current
    val description = stringResource(R.string.ds_drag_handle)
    val dismissLabel = stringResource(R.string.ds_dismiss)
    val inputMode = LocalInputModeManager.current
    var focused by remember { mutableStateOf(false) }
    Box(
        modifier
            .size(DemoSize.target)
            .then(
                if (onDismiss != null) {
                    Modifier
                        .focusProperties { canFocus = inputMode.inputMode == InputMode.Keyboard }
                        .onFocusChanged { focused = it.isFocused }
                        .clickable(
                            interactionSource = null,
                            indication = null,
                            onClickLabel = dismissLabel,
                            onClick = onDismiss,
                        )
                } else {
                    Modifier
                },
            ).then(if (focused) Modifier.border(DemoSize.selectedStroke, colors.accent, DemoShapes.card) else Modifier)
            .semantics { contentDescription = description },
        contentAlignment = Alignment.Center,
    ) {
        Box(
            Modifier
                .size(
                    width = DemoSize.handleWidth,
                    height = DemoSize.handleHeight,
                ).background(colors.hairline, CircleShape),
        )
    }
}

/** True inside a [DemoSheet]: a plain card there sits on the canvas colour, as rows on a sheet do in the design. */
internal val LocalOnSheet = staticCompositionLocalOf { false }
