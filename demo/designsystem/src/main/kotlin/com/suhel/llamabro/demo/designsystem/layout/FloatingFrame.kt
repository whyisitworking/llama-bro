package com.suhel.llamabro.demo.designsystem.layout

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Stable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.suhel.llamabro.demo.designsystem.effects.glass.Edge
import com.suhel.llamabro.demo.designsystem.effects.glass.FloatingLayer
import com.suhel.llamabro.demo.designsystem.effects.glass.LocalBackdrop
import com.suhel.llamabro.demo.designsystem.effects.glass.backdropSource
import com.suhel.llamabro.demo.designsystem.effects.glass.rememberBackdrop
import com.suhel.llamabro.demo.designsystem.foundation.LocalDemoColors
import com.suhel.llamabro.demo.designsystem.foundation.LocalGlass

/**
 * How tall a floating layer outside the screen is over its bottom (the Chat list layout's tabs, fade band and all), so
 * a [FloatingFrame] keeps its last content clear of it. The shell provides it; zero where nothing floats there.
 */
val LocalBottomOverlay = compositionLocalOf { 0.dp }

/**
 * A screen whose content runs edge to edge under floating bars (D148): [top] (the top bar, and on some screens a
 * search field) over the status bar, [bottom] (a chat's message bar) over the navigation bar and the keyboard. The
 * content gets the bars' heights as [content]'s padding, to pad its scroll with, so it starts clear of them and scrolls
 * on beneath. The content is the bars' [Backdrop]: under each bar it is blurred, as iOS's bars do, and veiled with
 * [ground], both easing out past the bar ([LocalGlass]'s bar), so what scrolls under softens rather than cuts. The
 * glass on the bars, and on the [overlay] (what floats over the content but isn't a bar: a FAB, a jump to the latest
 * message; its padding clears the bars whole, and it is drawn over them), is drawn over it. Before Android 12 there
 * is no blur and the veil is denser.
 */
@Composable
fun FloatingFrame(
    top: @Composable () -> Unit,
    modifier: Modifier = Modifier,
    bottom: @Composable () -> Unit = {},
    ground: Color = LocalDemoColors.current.surface,
    /** The colour the page is drawn on (the canvas; the drawer's panel), under the blurred copy of the page. */
    pageColor: Color = LocalDemoColors.current.canvas,
    overlay: @Composable BoxScope.(PaddingValues) -> Unit = {},
    /** Whether the bottom bar rides above the keyboard (a message bar) or stays put under it (the drawer's places). */
    bottomOverKeyboard: Boolean = true,
    /** The most the top bar's blur takes to ease out; null for the glass's own share of the bar (a plain top bar). */
    topEase: Dp? = null,
    /**
     * The same for the bottom bar. A tall one (the drawer's places) eased over its share would reach full strength well
     * inside itself, far from the line that starts it.
     */
    bottomEase: Dp? = null,
    content: @Composable (PaddingValues) -> Unit,
) {
    val below = LocalBottomOverlay.current
    val fade = LocalGlass.current.bar.fade
    // the page, drawn once into a layer that the bars and the overlay draw again, blurred or bent, under themselves
    val backdrop = rememberBackdrop(pageColor)
    // the bars' heights reach the content and the overlay as padding filled in while the frame lays out, read where
    // they are measured: everything is composed as usual, not during layout (F184), and lays out with the bars
    // measured this frame
    val padding = remember { FramePadding() }
    val clear = remember { FramePadding() }
    Layout(
        contents =
            listOf(
                { FloatingLayer(Edge.Top, ground, backdrop, ease = topEase, content = top) },
                {
                    FloatingLayer(
                        Edge.Bottom,
                        ground,
                        backdrop,
                        overKeyboard = bottomOverKeyboard,
                        ease = bottomEase,
                        content = bottom,
                    )
                },
                { Box(Modifier.fillMaxSize().backdropSource(backdrop)) { content(padding) } },
                {
                    // over the content and outside it, so its glass never draws itself; clear of the bars whole, fade
                    // band and all, and drawn after them, so nothing floating is hidden under a bar's blur
                    CompositionLocalProvider(LocalBackdrop provides backdrop) {
                        Box(Modifier.fillMaxSize()) { overlay(clear) }
                    }
                },
            ),
        modifier = modifier,
    ) { slots, constraints ->
        val bars = constraints.copy(minWidth = constraints.maxWidth, minHeight = 0)
        val topBar = slots[FrameSlot.TOP].map { it.measure(bars) }
        val bottomBar = slots[FrameSlot.BOTTOM].map { it.measure(bars) }
        // each layer's fade band lies over the content: the content clears the bar, not the band
        val band = fade.roundToPx()
        val topHeight = topBar.maxOfOrNull { it.height } ?: 0
        val bottomHeight = maxOf(bottomBar.maxOfOrNull { it.height } ?: 0, below.roundToPx())
        padding.set((topHeight - band).coerceAtLeast(0).toDp(), (bottomHeight - band).coerceAtLeast(0).toDp())
        clear.set(topHeight.toDp(), bottomHeight.toDp())
        val body = slots[FrameSlot.BODY].map { it.measure(constraints) }
        val over = slots[FrameSlot.OVER].map { it.measure(constraints) }
        val width = constraints.maxWidth
        val height = constraints.maxHeight
        layout(width, height) {
            body.forEach { it.place(0, 0) }
            topBar.forEach { it.place(0, 0) }
            bottomBar.forEach { it.place(0, height - (bottomBar.maxOfOrNull { b -> b.height } ?: 0)) }
            over.forEach { it.place(0, 0) }
        }
    }
}

/** The slots of a [FloatingFrame]'s layout, in the order its contents are listed. */
private object FrameSlot {
    const val TOP = 0
    const val BOTTOM = 1
    const val BODY = 2
    const val OVER = 3
}

/**
 * A [FloatingFrame]'s padding: its top and bottom are set as the frame lays out and are snapshot state, so what reads
 * them while it measures (a list's content padding, a padding modifier) is measured again when they change, with no
 * recomposition and no frame late.
 */
@Stable
private class FramePadding : PaddingValues {
    private var top by mutableStateOf(0.dp)
    private var bottom by mutableStateOf(0.dp)

    fun set(top: Dp, bottom: Dp) {
        if (this.top != top) this.top = top
        if (this.bottom != bottom) this.bottom = bottom
    }

    override fun calculateTopPadding(): Dp = top

    override fun calculateBottomPadding(): Dp = bottom

    override fun calculateLeftPadding(layoutDirection: LayoutDirection): Dp = 0.dp

    override fun calculateRightPadding(layoutDirection: LayoutDirection): Dp = 0.dp
}

/**
 * The padding [FloatingFrame] gave, its top and bottom only, with [extra] more at each end; read where it is used (a
 * padding modifier, a list's content padding), so it follows the frame's as it lays out.
 */
internal fun PaddingValues.vertical(extra: Dp = 0.dp, horizontal: Dp = 0.dp): PaddingValues =
    FramedPadding(this, extra, horizontal, top = true, bottom = true)

/** The padding [FloatingFrame] gave, its bottom only: what floats at the bottom of its overlay. */
fun PaddingValues.bottomOnly(): PaddingValues = FramedPadding(this, 0.dp, 0.dp, top = false, bottom = true)

/** The padding [FloatingFrame] gave, its top only. */
fun PaddingValues.topOnly(): PaddingValues = FramedPadding(this, 0.dp, 0.dp, top = true, bottom = false)

/** [base]'s top and bottom (where kept) with [extra] more and [horizontal] at each side, read from [base] each time. */
private class FramedPadding(
    private val base: PaddingValues,
    private val extra: Dp,
    private val horizontal: Dp,
    private val top: Boolean,
    private val bottom: Boolean,
) : PaddingValues {
    override fun calculateTopPadding(): Dp = if (top) base.calculateTopPadding() + extra else 0.dp

    override fun calculateBottomPadding(): Dp = if (bottom) base.calculateBottomPadding() + extra else 0.dp

    override fun calculateLeftPadding(layoutDirection: LayoutDirection): Dp = horizontal

    override fun calculateRightPadding(layoutDirection: LayoutDirection): Dp = horizontal
}
