package com.suhel.llamabro.demo.designsystem.effects.glass

import android.os.Build
import androidx.annotation.RequiresApi
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.windowInsetsBottomHeight
import androidx.compose.foundation.layout.windowInsetsTopHeight
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.BlurEffect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionOnScreen
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.toSize
import com.suhel.llamabro.demo.designsystem.foundation.BarGlass
import com.suhel.llamabro.demo.designsystem.foundation.FadeMask
import com.suhel.llamabro.demo.designsystem.foundation.LocalGlass
import com.suhel.llamabro.demo.designsystem.foundation.LocalGlassTier
import kotlin.math.ceil

/**
 * Whether the blur is progressive (Android 13 and up, where a view can run its own shader): its radius eases from full
 * at the screen's edge to none past the bar, as iOS's bars do. On Android 12 one even blur is faded out instead.
 */
private val progressive = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU

internal enum class Edge { Top, Bottom }

/**
 * A floating layer at [edge]: the page under it ([backdrop]'s, wherever it sits over it) blurred and veiled with
 * [ground], then [content], with the status bar's room above it (top) or the navigation bar's, and the keyboard's
 * unless [overKeyboard] is false (the tabs, which the keyboard covers), below it (bottom). Its fade band
 * ([BarGlass.fade]) lies on its inner side.
 */
@Composable
internal fun FloatingLayer(
    edge: Edge,
    ground: Color,
    backdrop: Backdrop?,
    overKeyboard: Boolean = true,
    /** The most the blur and the veil take to ease out, whatever the layer's height; null for the glass's share. */
    ease: Dp? = null,
    content: @Composable () -> Unit,
) {
    val page = backdrop?.page
    val style = LocalGlass.current.bar
    val easePx = ease?.let { with(LocalDensity.current) { it.toPx() } }
    val shaders = remember { if (progressive) ProgressiveBlur() else null }
    // where the layer sits over the page, so it draws the part of the page that lies under it
    var at by remember { mutableStateOf(Offset.Zero) }
    // the glass on the bar, which the bar draws in its own passes when the glass says so (D154)
    val container = remember(backdrop) { backdrop?.let(::GlassContainer) }
    val merging =
        LocalGlass.current.merges(LocalGlassTier.current) && page != null && shaders != null &&
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU
    SideEffect { container?.active = merging }
    Box(Modifier.fillMaxWidth().onGloballyPositioned { at = it.positionOnScreen() }) {
        val where = { at }
        if (page != null && shaders != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ShaderBlur(edge, ground, backdrop, shaders, where, container.takeIf { merging }, easePx)
        } else if (page != null) {
            EvenBlur(edge, backdrop, where, easePx)
        }
        // the veil: blended into the blur by the shader where it runs (D148); a flat layer over a plain blur or none
        if (shaders == null || page == null) {
            Box(
                Modifier.matchParentSize().drawBehind {
                    val veil = ground.copy(alpha = if (page != null) style.veil else style.bareVeil)
                    drawRect(eased(edge, size.height, style.easedOver(size.height, easePx).hold, veil))
                },
            )
        }
        CompositionLocalProvider(LocalBackdrop provides backdrop, LocalGlassContainer provides container) {
            LayerColumn(edge, style.fade, overKeyboard, content)
        }
    }
}

/**
 * A floating layer's [content] with the system bars' room beside it: the status bar's above it (top), the navigation
 * bar's and the keyboard's unless not [overKeyboard] below it (bottom), and the [fade] band on its inner side.
 */
@Composable
private fun LayerColumn(edge: Edge, fade: Dp, overKeyboard: Boolean, content: @Composable () -> Unit) {
    Column(Modifier.fillMaxWidth()) {
        if (edge == Edge.Top) {
            Spacer(Modifier.windowInsetsTopHeight(WindowInsets.statusBars))
            content()
            Spacer(Modifier.height(fade))
        } else {
            Spacer(Modifier.height(fade))
            content()
            val insets =
                if (overKeyboard) {
                    WindowInsets.navigationBars.union(
                        WindowInsets.ime,
                    )
                } else {
                    WindowInsets.navigationBars
                }
            Spacer(Modifier.windowInsetsBottomHeight(insets))
        }
    }
}

/**
 * The page under a bar at [at] on the screen, blurred progressively by [shaders] and veiled with [ground] (Android 13
 * and up), with the glass on the bar drawn in the same passes when it has a [container] (D154).
 */
@RequiresApi(Build.VERSION_CODES.TIRAMISU)
@Composable
private fun BoxScope.ShaderBlur(
    edge: Edge,
    ground: Color,
    backdrop: Backdrop,
    shaders: ProgressiveBlur,
    at: () -> Offset,
    container: GlassContainer?,
    easePx: Float?,
) {
    val page = backdrop.page ?: return
    val style = LocalGlass.current.bar
    // the blur runs on a copy of the page as much smaller as the blur can hide (F185, D162): drawn back up, the blur
    // hides the copy's softness, and where the blur eases out the copy fades into the page
    val small = rememberGraphicsLayer()
    val scale = style.reduction(LocalGlassTier.current)
    Box(
        Modifier.matchParentSize().drawWithCache {
            val reduced = IntSize(ceil(size.width / scale).toInt(), ceil(size.height / scale).toInt())
            val glass =
                container
                    ?.shapes
                    ?.values
                    ?.map { it.onBar(at(), scale, this) }
                    .orEmpty()
            val bar = style.easedOver(size.height, easePx)
            small.renderEffect = shaders.effect(BarPass(edge, reduced.toSize(), bar, ground, scale, glass), this)
            onDrawBehind {
                // its place on the screen less the page's, read here so either moving redraws it
                val over = at() - backdrop.origin
                small.record(reduced) {
                    scale(1f / scale, pivot = Offset.Zero) {
                        // the page's content on its own ground, so no clear part of the copy lets the sharp page show
                        // through: the ground covers every pixel of the copy, which is rounded up to a whole one, or a
                        // layer of an odd height leaves a half-clear last row that the blur reads past the edge
                        drawRect(backdrop.pageColor, size = Size(reduced.width * scale, reduced.height * scale))
                        translate(-over.x, -over.y) { drawLayer(page) }
                    }
                }
                clipRect { scale(scale, pivot = Offset.Zero) { drawLayer(small) } }
            }
        },
    )
}

/** The page under a bar at [at] on the screen under one even blur, faded out into the page (Android 12). */
@Composable
private fun BoxScope.EvenBlur(edge: Edge, backdrop: Backdrop, at: () -> Offset, easePx: Float?) {
    val page = backdrop.page ?: return
    val style = LocalGlass.current.bar
    val blur = with(LocalDensity.current) { style.blur.toPx() }
    Box(
        Modifier
            .matchParentSize()
            .graphicsLayer {
                renderEffect = BlurEffect(blur, blur, TileMode.Clamp)
                clip = true
            }.drawWithContent {
                drawRect(backdrop.pageColor)
                val over = at() - backdrop.origin
                translate(-over.x, -over.y) { drawLayer(page) }
                val hold = style.easedOver(size.height, easePx).hold
                drawRect(eased(edge, size.height, hold, FadeMask, style::blurAt), blendMode = BlendMode.DstIn)
            },
    )
}

/** This glass on a layer [height] tall: easing out over [ease] when it has one, unless the glass holds for longer. */
internal fun BarGlass.easedOver(height: Float, ease: Float?): BarGlass =
    if (ease == null || height <= ease) this else copy(hold = maxOf(hold, 1f - ease / height))

/**
 * How strong a floating layer's blur and veil are at [fraction] of the way from the screen's edge to the layer's inner
 * end: full to [hold], then easing (smoothstep) to none. The shader uses the same curve.
 */
private fun strength(fraction: Float, hold: Float): Float {
    val t = ((fraction - hold) / (1f - hold)).coerceIn(0f, 1f)
    return 1f - t * t * (3f - 2f * t)
}

/**
 * [color] over a layer [height] tall, at [strength] from its screen edge ([edge]) inward, in even steps; a blur's
 * mask passes its [shape] of that strength (D175), so it eases out as the shader's does.
 */
private fun eased(
    edge: Edge,
    height: Float,
    hold: Float,
    color: Color,
    shape: (Float) -> Float = { it },
): Brush {
    val stops =
        Array(EASE_STEPS + 1) { i ->
            val at = i / EASE_STEPS.toFloat()
            val fromEdge = if (edge == Edge.Top) at else 1f - at
            at to color.copy(alpha = color.alpha * shape(strength(fromEdge, hold)))
        }
    return Brush.verticalGradient(*stops, endY = height)
}

private const val EASE_STEPS = 12
