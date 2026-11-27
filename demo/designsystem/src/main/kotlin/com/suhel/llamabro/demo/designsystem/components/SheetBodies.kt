package com.suhel.llamabro.demo.designsystem.components

import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import com.suhel.llamabro.demo.designsystem.effects.edgeFade
import com.suhel.llamabro.demo.designsystem.foundation.DemoMotion
import com.suhel.llamabro.demo.designsystem.foundation.DemoShapes
import com.suhel.llamabro.demo.designsystem.foundation.DemoSize
import com.suhel.llamabro.demo.designsystem.foundation.DemoSpacing
import com.suhel.llamabro.demo.designsystem.foundation.LocalDemoColors
import com.suhel.llamabro.demo.designsystem.foundation.animationsDisabled
import com.suhel.llamabro.demo.designsystem.layout.Gap
import com.suhel.llamabro.demo.designsystem.layout.gutterContainer
import com.suhel.llamabro.demo.designsystem.layout.gutterEdge
import com.suhel.llamabro.demo.designsystem.layout.vertical
import com.suhel.llamabro.demo.designsystem.patterns.models.LocalEdgeBleed
import kotlinx.coroutines.flow.first

/**
 * A sheet's body without a scroll of its own: the content, then [pinned] after it. [foot] puts [pinned] in the
 * expandable sheet's [SheetFoot] instead ([SheetFrame] standing in for a model's card); otherwise it follows the
 * content a [Gap.Item] apart, as a plain sheet's last part.
 */
@Composable
internal fun SheetBody(
    content: @Composable ColumnScope.() -> Unit,
    modifier: Modifier = Modifier,
    pinned: (@Composable ColumnScope.() -> Unit)? = null,
    foot: Boolean = false,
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
                Column(onGutter, Arrangement.spacedBy(Gap.Item.size), content = content)
                SheetFoot(checkNotNull(pinned), Modifier.padding(top = Gap.Item.size))
            } else {
                Column(onGutter, Arrangement.spacedBy(Gap.Item.size)) {
                    content()
                    pinned?.invoke(this)
                }
            }
        }
    }
}

/**
 * An expandable sheet's body: the content scrolls in a column [DemoSize.sheetCompactHeight] tall from the first frame
 * (the screen's height when that is less), and the sheet's top is where it settles: nothing that lands later moves it.
 * Once the content is scrolled (pulled up, or brought into view), the body grows
 * until the sheet's top meets the status bar, animated, so the sheet rises rather than jumping there. The
 * scroll's foot fades while there is more under it, so a page's first line under the foot's hairline reads as
 * continuing. [pinned] sits in the foot under the scroll, so it never scrolls away.
 */
@Composable
internal fun ExpandableBody(
    content: @Composable ColumnScope.() -> Unit,
    pinned: (@Composable ColumnScope.() -> Unit)?,
    modifier: Modifier = Modifier,
) {
    val scroll = rememberScrollState()
    val density = LocalDensity.current
    // the full height is the window's less the status bar, the handle and the navigation bar: from the window and the
    // insets, never from the sheet's live position, which a scroll during the opening slide or a drag would overshoot
    val window = LocalWindowInfo.current.containerSize.height
    val statusBar = WindowInsets.statusBars.getTop(density)
    val navigationBar = WindowInsets.navigationBars.getBottom(density)
    val handle = with(density) { DemoSize.target.roundToPx() }
    val fullPx = fullBodyPx(window, statusBar, navigationBar, handle)
    val stillNow = rememberUpdatedState(animationsDisabled())
    val growth = remember { SheetGrowth { stillNow.value } }
    var full by growth.full
    LaunchedEffect(scroll) {
        snapshotFlow { scroll.value > 0 }.first { it }
        full = true
    }
    val compact = DemoSize.sheetCompactHeight
    val target = if (full) with(density) { fullPx.toDp() }.coerceAtLeast(compact) else compact
    val screenPx =
        with(density) {
            LocalConfiguration.current.screenHeightDp.dp
                .roundToPx()
        }
    val compactPx = with(density) { compact.roundToPx() }
    val still = animationsDisabled()
    val height by animateDpAsState(
        target,
        if (still) snap() else tween(DemoMotion.ENTER_MILLIS, easing = DemoMotion.standard),
        label = "sheet height",
    )
    CompositionLocalProvider(LocalOnSheet provides true) {
        Column(
            modifier
                .fillMaxWidth()
                // Material anchors the sheet's top at the window's height less the sheet's first measured height and
                // shows it as soon as that height isn't 0. A first pass in a window not yet given its full height
                // anchored the top near the screen's top, and the sheet rose there and dropped a frame later (D119):
                // until the window has room for the compact height, the body measures 0, so the show waits and its
                // first target is the compact height's
                .layout { measurable, constraints ->
                    if (sheetHeld(constraints.maxHeight, compactPx, screenPx)) {
                        layout(constraints.maxWidth, 0) {}
                    } else {
                        val placeable = measurable.measure(constraints)
                        layout(placeable.width, placeable.height) { placeable.place(0, 0) }
                    }
                }.height(height)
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
                        .padding(bottom = if (pinned != null) Gap.Item.size else 0.dp),
                    Arrangement.spacedBy(Gap.Item.size),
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
 * been given its height. A screen shorter than the compact height shows the sheet at the screen's height.
 */
internal fun sheetHeld(maxHeightPx: Int, bodyPx: Int, screenPx: Int): Boolean =
    maxHeightPx != Constraints.Infinity && maxHeightPx < bodyPx &&
        maxHeightPx * HELD_SHARE_DEN < screenPx * HELD_SHARE_NUM

private const val HELD_SHARE_NUM = 9

private const val HELD_SHARE_DEN = 10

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
        Arrangement.spacedBy(Gap.Block.size, Alignment.CenterVertically),
    ) { CompositionLocalProvider(LocalEdgeBleed provides FootBleed) { pinned() } }
}

/** How far a sheet's foot reaches past the gutter: an icon's inset in its 48 dp target. */
private val FootBleed = (DemoSize.target - DemoSize.icon) / 2

/**
 * The sheet as [DemoSheet] draws it, in place, without the window: for previews, screenshot tests and the gallery,
 * where a modal window can't be rendered. [pinned] sits in the sheet's foot.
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
