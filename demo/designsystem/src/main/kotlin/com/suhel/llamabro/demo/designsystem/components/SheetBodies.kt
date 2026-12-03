package com.suhel.llamabro.demo.designsystem.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import com.suhel.llamabro.demo.designsystem.effects.edgeFade
import com.suhel.llamabro.demo.designsystem.foundation.DemoShapes
import com.suhel.llamabro.demo.designsystem.foundation.DemoSize
import com.suhel.llamabro.demo.designsystem.foundation.DemoSpacing
import com.suhel.llamabro.demo.designsystem.foundation.LocalDemoColors
import com.suhel.llamabro.demo.designsystem.layout.ScrollStack
import com.suhel.llamabro.demo.designsystem.layout.gutterContainer
import com.suhel.llamabro.demo.designsystem.layout.gutterEdge
import com.suhel.llamabro.demo.designsystem.layout.vertical
import com.suhel.llamabro.demo.designsystem.patterns.models.LocalEdgeBleed
import kotlin.math.roundToInt

/**
 * A plain sheet's body: the content, then [pinned] after it. With [scrolls] the content scrolls when it is taller
 * than the room over [pinned], so its last action can always be reached; off in [SheetFrame], which is as tall as its
 * content. [foot] puts [pinned] in the expandable sheet's [SheetFoot] instead ([SheetFrame] standing in for a model's
 * card); otherwise it follows the content a [DemoSpacing.item] apart, as the sheet's last part.
 */
@Composable
internal fun SheetBody(
    content: @Composable ColumnScope.() -> Unit,
    modifier: Modifier = Modifier,
    pinned: (@Composable ColumnScope.() -> Unit)? = null,
    foot: Boolean = false,
    scrolls: Boolean = false,
    /**
     * The content's own height, whenever it changes: what it needs, not the room it is given, so a window inset that
     * changes as the sheet moves is never taken for new content (F215). Only with [scrolls].
     */
    onContentHeight: ((Int) -> Unit)? = null,
) {
    val inFoot = foot && pinned != null
    CompositionLocalProvider(LocalOnSheet provides true) {
        Column(
            modifier
                .fillMaxWidth()
                .gutterContainer()
                .navigationBarsPadding()
                // the foot holds its own space under its action, and its own sides (it bleeds past the gutter)
                .padding(bottom = if (inFoot) 0.dp else DemoSpacing.item),
        ) {
            val onGutter = Modifier.fillMaxWidth().padding(horizontal = DemoSpacing.gutter).gutterEdge()
            if (inFoot) {
                Column(onGutter, Arrangement.spacedBy(DemoSpacing.item), content = content)
                SheetFoot(checkNotNull(pinned), Modifier.padding(top = DemoSpacing.item))
            } else {
                Column(onGutter, Arrangement.spacedBy(DemoSpacing.item)) {
                    if (scrolls) {
                        ScrollStack(DemoSpacing.item, Modifier.weight(1f, fill = false)) {
                            // measured inside the scroll, with no height limit: the content's own height
                            Column(
                                Modifier.onSizeChanged { onContentHeight?.invoke(it.height) },
                                Arrangement.spacedBy(DemoSpacing.item),
                                content = content,
                            )
                        }
                    } else {
                        content()
                    }
                    pinned?.invoke(this)
                }
            }
        }
    }
}

/**
 * An expandable sheet's body: the content scrolls in a column [DemoSize.sheetCompactHeight] tall from the first frame
 * (its full height when that is less), and the sheet's top is where it settles: nothing that lands later moves it.
 * Once the content is scrolled (pulled up, or brought into view), the body grows
 * until the sheet's top meets the status bar, animated, so the sheet rises rather than jumping there; pulled down
 * from there with the page at its top (or by the handle or the foot) it returns to the compact height, and only from
 * there does a drag close it (D186, [SheetStops]). The
 * scroll's foot fades while there is more under it, so a page's first line under the foot's hairline reads as
 * continuing. [pinned] sits in the foot under the scroll, so it never scrolls away.
 */
@Composable
internal fun ExpandableBody(
    content: @Composable ColumnScope.() -> Unit,
    pinned: (@Composable ColumnScope.() -> Unit)?,
    stops: SheetStops,
    modifier: Modifier = Modifier,
) {
    val scroll = rememberScrollState()
    val density = LocalDensity.current
    val growth = remember(stops) { SheetGrowth(stops) }
    // a scroll grows the sheet, and again after it has returned to compact (D186)
    LaunchedEffect(scroll) {
        // the scroll's position, not whether it is scrolled: a sheet the handle or the foot took back to compact while
        // the page stayed scrolled must grow again at the next scroll
        snapshotFlow { scroll.value }.collect { at -> if (at > 0 && !stops.full.value) growth.grow() }
    }
    val screenPx =
        with(density) {
            LocalConfiguration.current.screenHeightDp.dp
                .roundToPx()
        }
    CompositionLocalProvider(LocalOnSheet provides true) {
        Column(
            modifier
                .fillMaxWidth()
                // Material anchors the sheet's top at the window's height less the sheet's first measured height and
                // shows it as soon as that height isn't 0. A first pass in a window not yet given its full height
                // anchored the top near the screen's top, and the sheet rose there and dropped a frame later (D119):
                // until the window has room for the compact height, the body measures 0, so the show waits and its
                // first target is the compact height's. Otherwise the height is the stops' (D186), read here in the
                // layout phase so a drag or an animation never recomposes
                .layout { measurable, constraints ->
                    if (sheetHeld(constraints.maxHeight, stops.compactPx.roundToInt(), screenPx)) {
                        layout(constraints.maxWidth, 0) {}
                    } else {
                        val height =
                            stops.heightPx.floatValue
                                .roundToInt()
                                .coerceIn(constraints.minHeight, constraints.maxHeight)
                        val placeable = measurable.measure(constraints.copy(minHeight = height, maxHeight = height))
                        layout(placeable.width, placeable.height) { placeable.place(0, 0) }
                    }
                }.nestedScroll(stops.connection)
                .gutterContainer()
                .navigationBarsPadding()
                .padding(bottom = if (pinned == null) DemoSpacing.item else 0.dp),
        ) {
            Column(
                Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    // where the scroll shows its content, for a part that asks whether it is in view (SheetGrowth)
                    .onGloballyPositioned { growth.viewport = it.boundsInRoot() }
                    .edgeFade({ scroll.canScrollForward })
                    .verticalScroll(scroll)
                    .testTag(DsTags.SHEET_SCROLL),
            ) {
                // the gutter's mark on a node of its own, inside the padding: on the scroll's node it would merge into
                // the scroll's semantics and be measured from the sheet's edge, as the plain sheet's isn't
                Column(
                    Modifier
                        .fillMaxWidth()
                        .padding(horizontal = DemoSpacing.gutter)
                        .gutterEdge()
                        // the page's end keeps an item's gap from the foot's hairline
                        .padding(bottom = if (pinned != null) DemoSpacing.item else 0.dp),
                    Arrangement.spacedBy(DemoSpacing.item),
                ) {
                    CompositionLocalProvider(LocalSheetGrowth provides growth) {
                        content()
                    }
                }
            }
            if (pinned != null) SheetFoot(pinned, ruled = { scroll.canScrollForward })
        }
    }
}

/**
 * Whether an expandable sheet's body holds itself at 0 (so Material doesn't show the sheet yet): while the window gives
 * it less than the compact height ([bodyPx]) and less than nine tenths of the screen ([screenPx]), the window has not
 * been given its height.
 */
internal fun sheetHeld(maxHeightPx: Int, bodyPx: Int, screenPx: Int): Boolean =
    maxHeightPx != Constraints.Infinity && maxHeightPx < bodyPx &&
        maxHeightPx * HELD_SHARE_DEN < screenPx * HELD_SHARE_NUM

private const val HELD_SHARE_NUM = 9

private const val HELD_SHARE_DEN = 10

/** An expandable sheet's two heights, its body's: what it opens at and what it grows to. */
@Immutable
internal data class SheetHeights(val compactPx: Int, val fullPx: Int)

/**
 * An expandable sheet's heights in this window. Both come from the window and the insets, never from the sheet's live
 * position, which a scroll during the opening slide or a drag would overshoot. The compact one is
 * [DemoSize.sheetCompactHeight], or the full one where the window is too short for it.
 */
@Composable
internal fun sheetHeights(): SheetHeights {
    val density = LocalDensity.current
    val full =
        fullBodyPx(
            windowPx = LocalWindowInfo.current.containerSize.height,
            statusBarPx = WindowInsets.statusBars.getTop(density),
            navigationBarPx = WindowInsets.navigationBars.getBottom(density),
            handlePx = with(density) { DemoSize.target.roundToPx() },
        )
    return SheetHeights(minOf(with(density) { DemoSize.sheetCompactHeight.roundToPx() }, full), full)
}

/**
 * An expandable sheet's body at full height: the window less the status bar (the sheet's top meets it), the
 * handle above the body and the navigation bar under it. Never from the sheet's live position.
 */
internal fun fullBodyPx(windowPx: Int, statusBarPx: Int, navigationBarPx: Int, handlePx: Int): Int =
    windowPx - statusBarPx - handlePx - navigationBarPx

/**
 * An expandable sheet's pinned foot: at least [DemoSize.sheetFoot] tall, one button with 8 dp above and below, and
 * never clipped: a taller action grows it (the card's foot is made one row, exactly 64 dp, by its caller). A hairline
 * marks its top edge while content runs under it ([ruled]), so a table row isn't cut right above the button with
 * nothing between. It bleeds [FootBleed] past the gutter ([LocalEdgeBleed]): a download panel's
 * 48 dp targets fit inside it while their marks meet the gutter (F130); content on the gutter uses [OnGutter].
 */
@Composable
private fun SheetFoot(
    pinned: @Composable ColumnScope.() -> Unit,
    modifier: Modifier = Modifier,
    ruled: () -> Boolean = { false },
) {
    val rule = LocalDemoColors.current.hairline
    Column(
        modifier
            .fillMaxWidth()
            // at least a button's foot; never clipped, so a taller action grows it rather than cut
            .heightIn(min = DemoSize.sheetFoot)
            .drawBehind {
                if (ruled()) {
                    val y = DemoSize.hairline.toPx() / 2
                    drawLine(rule, Offset(0f, y), Offset(size.width, y), DemoSize.hairline.toPx())
                }
            }.testTag(DsTags.SHEET_FOOT)
            .padding(
                horizontal = DemoSpacing.gutter - FootBleed,
                vertical = (DemoSize.sheetFoot - DemoSize.button) / 2,
            ),
        Arrangement.spacedBy(DemoSpacing.block, Alignment.CenterVertically),
    ) { CompositionLocalProvider(LocalEdgeBleed provides FootBleed) { pinned() } }
}

/** How far a sheet's foot reaches past the gutter: an icon's inset in its 48 dp target. */
private val FootBleed = (DemoSize.target - DemoSize.icon) / 2

/**
 * The sheet as [DemoSheet] draws it, in place, without the window: for previews, the gallery and the
 * sample snapshots (D178), where a modal window can't be rendered. [pinned] sits in the sheet's foot.
 */
@Composable
fun SheetFrame(
    modifier: Modifier = Modifier,
    pinned: (@Composable ColumnScope.() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    val colors = LocalDemoColors.current
    Column(
        modifier.fillMaxWidth().clip(DemoShapes.sheet).background(colors.surface),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        GrabHandle()
        SheetBody(content, pinned = pinned, foot = true)
    }
}
