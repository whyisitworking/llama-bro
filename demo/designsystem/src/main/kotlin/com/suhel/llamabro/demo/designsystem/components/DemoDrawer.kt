package com.suhel.llamabro.demo.designsystem.components

import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.AnchoredDraggableDefaults
import androidx.compose.foundation.gestures.AnchoredDraggableState
import androidx.compose.foundation.gestures.DraggableAnchors
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.anchoredDraggable
import androidx.compose.foundation.gestures.animateTo
import androidx.compose.foundation.gestures.snapTo
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.BlurEffect
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import com.suhel.llamabro.demo.designsystem.R
import com.suhel.llamabro.demo.designsystem.effects.glass.LocalGlassChips
import com.suhel.llamabro.demo.designsystem.effects.softShadow
import com.suhel.llamabro.demo.designsystem.foundation.DemoColors
import com.suhel.llamabro.demo.designsystem.foundation.DemoElevation
import com.suhel.llamabro.demo.designsystem.foundation.DemoMotion
import com.suhel.llamabro.demo.designsystem.foundation.DemoSize
import com.suhel.llamabro.demo.designsystem.foundation.DemoSpacing
import com.suhel.llamabro.demo.designsystem.foundation.DemoType
import com.suhel.llamabro.demo.designsystem.foundation.LocalDemoColors
import com.suhel.llamabro.demo.designsystem.foundation.animationsDisabled
import com.suhel.llamabro.demo.designsystem.foundation.scrim
import kotlin.math.roundToInt

/**
 * The Sidebar layout's drawer (D145, D148): the page slides right to show [drawerContent] beneath it, which holds still
 * on the [DemoColors.panel] ground, a step lighter than the page, coming into focus from a blur and a touch smaller as
 * the page slides off it; the page casts a soft shadow on it and is dimmed with
 * the theme's scrim, and a tap on it closes the drawer. A drag on the page opens and closes it. [open] says whether it
 * is shown; the user's drag or that tap reports through [onOpenChange]. Closed, the drawer is not composed, so neither
 * a screen reader nor a test finds it under the page. With [gesturesEnabled] false a drag cannot open it (the page
 * is not draggable); an open drawer still closes by a drag or the scrim tap, and [open] opens it from code.
 */
@Composable
fun DemoDrawer(
    open: Boolean,
    onOpenChange: (Boolean) -> Unit,
    drawerContent: @Composable ColumnScope.() -> Unit,
    modifier: Modifier = Modifier,
    gesturesEnabled: Boolean = true,
    content: @Composable () -> Unit,
) {
    val colors = LocalDemoColors.current
    val closeMenu = stringResource(R.string.ds_close_menu)
    val still = animationsDisabled()
    BoxWithConstraints(modifier.fillMaxSize().background(colors.panel)) {
        val width = with(LocalDensity.current) { minOf(maxWidth, DemoSize.drawerWidth).toPx() }
        val state = remember { AnchoredDraggableState(if (open) DrawerValue.Open else DrawerValue.Closed) }
        SideEffect {
            state.updateAnchors(
                DraggableAnchors {
                    DrawerValue.Closed at 0f
                    DrawerValue.Open at width
                },
            )
        }
        val reportOpen by rememberUpdatedState(onOpenChange)
        LaunchedEffect(open) {
            val target = if (open) DrawerValue.Open else DrawerValue.Closed
            if (still) state.snapTo(target) else state.animateTo(target, tween(DemoMotion.STANDARD_MILLIS))
        }
        LaunchedEffect(state) { snapshotFlow { state.settledValue }.collect { reportOpen(it == DrawerValue.Open) } }
        // a keyboard left up by the page (the message bar) closes as the drawer opens: the drawer's places were pushed
        // up over its list, and the page's field it served is out of reach under the scrim
        val focus = LocalFocusManager.current
        val keyboard = LocalSoftwareKeyboardController.current
        LaunchedEffect(state) {
            snapshotFlow { state.targetValue == DrawerValue.Open }.collect { opening ->
                if (opening) {
                    focus.clearFocus()
                    keyboard?.hide()
                }
            }
        }
        val shown by remember { derivedStateOf { state.offset.let { !it.isNaN() && it > 0f } } }
        if (shown || state.targetValue == DrawerValue.Open) {
            DrawerPanel(state, width, still, drawerContent)
        }
        Box(
            Modifier
                .fillMaxSize()
                .offset { IntOffset(state.offset.takeUnless { it.isNaN() }?.roundToInt() ?: 0, 0) }
                .then(if (shown) Modifier.softShadow(RectangleShape, colors, DemoElevation.drawer) else Modifier)
                .background(colors.canvas)
                .anchoredDraggable(
                    state,
                    Orientation.Horizontal,
                    enabled = gesturesEnabled || state.settledValue == DrawerValue.Open,
                    flingBehavior = drawerFling(state),
                ),
        ) {
            content()
            if (shown) {
                // the theme's scrim, as the sheets use: the ink would lay a light haze over the page in dark (F131)
                Box(
                    Modifier
                        .matchParentSize()
                        .drawBehind { drawRect(colors.scrim, alpha = (state.offset / width).coerceIn(0f, 1f)) }
                        .clickable(interactionSource = null, indication = null) { reportOpen(false) }
                        .semantics { contentDescription = closeMenu },
                )
            }
        }
    }
}

/**
 * The drawer's column, [width] wide: it comes into focus as the page slides off it ([state]), from a blur and a touch
 * smaller, growing from its edge; [still] (animations off) leaves out the blur.
 */
@Composable
private fun DrawerPanel(
    state: AnchoredDraggableState<DrawerValue>,
    width: Float,
    still: Boolean,
    content: @Composable ColumnScope.() -> Unit,
) {
    val density = LocalDensity.current
    val focus = with(density) { DemoMotion.drawerFocusBlur.toPx() }
    Column(
        Modifier
            .fillMaxHeight()
            .width(with(density) { width.toDp() })
            .graphicsLayer {
                val open = (state.offset / width).takeUnless { it.isNaN() }?.coerceIn(0f, 1f) ?: 1f
                val scale = DRAWER_START_SCALE + (1f - DRAWER_START_SCALE) * open
                scaleX = scale
                scaleY = scale
                transformOrigin = TransformOrigin(0f, 0.5f)
                val blur = focus * (1f - open)
                renderEffect = if (blur >= 0.5f && !still) BlurEffect(blur, blur, TileMode.Decal) else null
            },
        content = content,
    )
}

/** How small the drawer starts as it opens, before it grows to its size with the slide (D148). */
private const val DRAWER_START_SCALE = 0.96f

@Composable
private fun drawerFling(state: AnchoredDraggableState<DrawerValue>) =
    AnchoredDraggableDefaults.flingBehavior(state, animationSpec = tween(DemoMotion.STANDARD_MILLIS))

/**
 * The head of the Sidebar drawer (D126): as tall as the chat's [TopBar] ([DemoSize.topBar], D145), so the two titles
 * share a line at any font scale; the app's [title] in the quiet serif on the 24 dp line the history's text
 * starts on, and at the end its one action, a 48 dp icon in the ink ([actionIcon], spoken as [actionLabel]: New chat),
 * whose glyph ends on the same 24 dp line on the right. A heading for a screen reader.
 */
@Composable
fun DrawerHead(
    title: String,
    actionIcon: ImageVector,
    actionLabel: String,
    onAction: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier
            .fillMaxWidth()
            .heightIn(min = DemoSize.topBar)
            .padding(start = DemoSpacing.section, end = DemoSpacing.compact),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            title,
            Modifier.weight(1f).semantics { heading() },
            color = LocalDemoColors.current.ink,
            style = DemoType.sidebarTitle,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        CompositionLocalProvider(LocalGlassChips provides true) { IconAction(actionIcon, actionLabel, onAction) }
    }
}

/** How far above the drawer's foot its hairline is: where the foot's glass is whole from (D245). */
val DrawerFootEase: Dp = DemoSpacing.block

/**
 * The foot of the Sidebar drawer (D126): a hairline, then its [content], the labelled places ([NavRow]s: Models,
 * Settings) that replaced a row of bare icons, so they read as places to go and not as mystery glyphs. Inset 12 dp
 * like the history's rows, so their text starts on the same line.
 */
@Composable
fun DrawerFoot(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    Column(
        modifier
            .fillMaxWidth()
            .padding(horizontal = DemoSpacing.compact)
            .padding(top = DrawerFootEase, bottom = DemoSpacing.item),
    ) {
        Box(Modifier.fillMaxWidth().height(DemoSize.hairline).background(LocalDemoColors.current.hairline))
        Spacer(Modifier.height(DemoSpacing.block))
        content()
    }
}
