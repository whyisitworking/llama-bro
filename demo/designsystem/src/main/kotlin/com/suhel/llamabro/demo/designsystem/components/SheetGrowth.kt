package com.suhel.llamabro.demo.designsystem.components

import androidx.compose.animation.core.animate
import androidx.compose.animation.core.tween
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.runtime.Composable
import androidx.compose.runtime.MutableFloatState
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.toSize
import com.suhel.llamabro.demo.designsystem.foundation.DemoMotion
import com.suhel.llamabro.demo.designsystem.foundation.animationsDisabled
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.abs

/** Where an expandable sheet's height can rest (D186). */
internal enum class Stop { Compact, Full }

/**
 * Where a sheet [heightPx] tall, between [compactPx] and [fullPx], settles when let go moving at [velocityPx] (downward
 * positive): by the speed when it is at least [thresholdPx] (down to compact, up to full), otherwise at the nearer
 * stop, the midpoint going to full.
 */
internal fun stopFor(
    heightPx: Float,
    compactPx: Float,
    fullPx: Float,
    velocityPx: Float,
    thresholdPx: Float,
): Stop =
    when {
        abs(velocityPx) >= thresholdPx -> if (velocityPx > 0f) Stop.Compact else Stop.Full
        heightPx - compactPx < fullPx - heightPx -> Stop.Compact
        else -> Stop.Full
    }

/**
 * An expandable sheet's height and its two stops, compact and full (D186). Material's sheet has only Expanded and
 * Hidden, so the middle stop is ours, in the body's height, as growth already was (D119). [full] is the stop the sheet
 * is at or going to: set when it grows, cleared when it settles at compact, never by a drag part-way, so a gesture
 * that began at full is ours to its end: it can shrink the sheet to compact but never dismiss it in one go. At
 * compact [full] is false and Material's drag dismisses as before.
 */
@Stable
internal class SheetStops(
    private val scope: CoroutineScope,
    private val stillNow: () -> Boolean,
    heights: SheetHeights,
) {
    var compactPx: Float = heights.compactPx.toFloat()
        private set

    var fullPx: Float = heights.fullPx.toFloat()
        private set

    /** Material's own fling threshold ([DemoMotion.sheetFlingVelocity]) in px/s. */
    private var thresholdPx: Float = 0f

    /** The body's height; read in the layout phase, so a drag or an animation never recomposes. */
    val heightPx: MutableFloatState = mutableFloatStateOf(compactPx)

    val full: MutableState<Boolean> = mutableStateOf(false)

    private var animation: Job? = null
    private var flung = false

    /**
     * The current measures. A sheet resting at a stop follows it when its height changes (a window resized); a height
     * held anywhere else, by a finger or an animation, is never moved by a recomposition that changes nothing.
     */
    fun update(heights: SheetHeights, thresholdPx: Float) {
        val old = stopPx
        compactPx = heights.compactPx.toFloat()
        fullPx = heights.fullPx.toFloat()
        this.thresholdPx = thresholdPx
        val resting = animation?.isActive != true && abs(heightPx.floatValue - old) < SETTLED_PX
        if (resting && stopPx != old) heightPx.floatValue = stopPx
    }

    /** The height of the stop the sheet is at or going to. */
    private val stopPx: Float get() = if (full.value) fullPx else compactPx

    /** Takes the sheet to full over [DemoMotion.ENTER_MILLIS]; returns once it stands there, or a finger took it. */
    suspend fun grow() {
        if (full.value) {
            animation?.join()
            return
        }
        if (fullPx <= compactPx) return
        full.value = true
        animateTo(fullPx)
    }

    /**
     * A drag of [deltaY] (downward positive) from a sheet at full: the height follows the finger between the stops.
     * Returns what it takes of the delta: all of a downward one, so a gesture that began at full never reaches
     * Material's dismissal; of an upward one only what the height can still grow by.
     */
    fun drag(deltaY: Float): Float {
        if (!full.value) return 0f
        animation?.cancel()
        val height = heightPx.floatValue
        val moved = (height - deltaY).coerceIn(compactPx, fullPx)
        heightPx.floatValue = moved
        return if (deltaY > 0f) deltaY else height - moved
    }

    /** Lets go of a drag at [velocityY] (downward positive): to the stop [stopFor] names. */
    suspend fun settle(velocityY: Float) {
        if (!full.value) return
        when (stopFor(heightPx.floatValue, compactPx, fullPx, velocityY, thresholdPx)) {
            Stop.Full -> {
                animateTo(fullPx)
            }

            Stop.Compact -> {
                full.value = false
                animateTo(compactPx)
            }
        }
    }

    private suspend fun animateTo(target: Float) {
        animation?.cancel()
        if (stillNow() || abs(heightPx.floatValue - target) < SETTLED_PX) {
            heightPx.floatValue = target
            return
        }
        val job =
            scope.launch {
                animate(
                    heightPx.floatValue,
                    target,
                    animationSpec = tween(DemoMotion.ENTER_MILLIS, easing = DemoMotion.standard),
                ) { value, _ -> heightPx.floatValue = value }
            }
        animation = job
        job.join()
    }

    /**
     * What a scroll in the page does to the sheet, child first: a downward scroll the page can't take (it is at its
     * top) shrinks a full sheet towards compact; an upward one on a sheet part-way grows it back with the finger;
     * released part-way, [settle] takes all the velocity, so Material's sheet never sees a fling that would hide it.
     */
    val connection: NestedScrollConnection =
        object : NestedScrollConnection {
            override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset =
                // drag() takes nothing unless the sheet is full
                if (source == NestedScrollSource.UserInput && available.y < 0f && heightPx.floatValue < fullPx) {
                    Offset(0f, drag(available.y))
                } else {
                    Offset.Zero
                }

            override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset =
                if (source == NestedScrollSource.UserInput && full.value && available.y > 0f) {
                    Offset(0f, drag(available.y))
                } else {
                    Offset.Zero
                }

            override suspend fun onPreFling(available: Velocity): Velocity {
                // a settle cancelled before it returned must not leave the flag for this gesture's post-fling
                flung = false
                if (!full.value || heightPx.floatValue >= fullPx - SETTLED_PX) return Velocity.Zero
                flung = true
                settle(available.y)
                return Velocity(0f, available.y)
            }

            override suspend fun onPostFling(consumed: Velocity, available: Velocity): Velocity {
                val handled = flung
                flung = false
                if (handled || !full.value) return Velocity.Zero
                settle(available.y)
                return Velocity(0f, available.y)
            }
        }
}

private const val SETTLED_PX = 0.5f

/** The drag that takes a full sheet down to compact, for the whole sheet: the page's scroll takes its own first. */
@Composable
internal fun Modifier.sheetDrag(stops: SheetStops): Modifier {
    val state = rememberDraggableState { stops.drag(it) }
    return draggable(
        state,
        Orientation.Vertical,
        enabled = stops.full.value,
        onDragStopped = { stops.settle(it) },
    )
}

/** The [SheetStops] of an expandable sheet in this window, opening at its compact height. */
@Composable
internal fun rememberSheetStops(): SheetStops {
    val scope = rememberCoroutineScope()
    val still = rememberUpdatedState(animationsDisabled())
    val heights = sheetHeights()
    val flingPx = with(LocalDensity.current) { DemoMotion.sheetFlingVelocity.toPx() }
    val stops = remember { SheetStops(scope, { still.value }, heights) }
    SideEffect { stops.update(heights, flingPx) }
    return stops
}

/**
 * An expandable sheet's growth to its full height, asked for by its content rather than by a scroll. [grow] takes the
 * sheet to its full height with its scroll held, and returns once it stands there; [shows] says whether a part lies
 * wholly in the sheet's scroll as it is now.
 */
@Stable
class SheetGrowth internal constructor(private val stops: SheetStops) {
    /** The scroll's viewport in the root, written as it is placed; never read in composition. */
    internal var viewport: Rect = Rect.Zero

    fun shows(bounds: Rect): Boolean = bounds.top >= viewport.top && bounds.bottom <= viewport.bottom

    suspend fun grow() {
        stops.grow()
        withFrameNanos { }
    }
}

/** The expandable sheet the content is in; null anywhere else. */
internal val LocalSheetGrowth = staticCompositionLocalOf<SheetGrowth?> { null }

/**
 * A part of an expandable sheet's content that a person's action brings into view (the card's "Get another size"
 * brings the size Get would fetch, D121): put [modifier] on it, then call [reveal].
 */
@Stable
class SheetReveal internal constructor(private val growth: SheetGrowth?) {
    private val requester = BringIntoViewRequester()

    /** The part's own bounds in the root, unclipped: where it is, on screen or not. */
    private var bounds: Rect? = null

    val modifier: Modifier =
        Modifier
            .bringIntoViewRequester(requester)
            .onGloballyPositioned { bounds = Rect(it.positionInRoot(), it.size.toSize()) }

    /**
     * One motion, never two at once: when the part isn't wholly in view the sheet grows with its scroll held, while
     * whatever opened the part unfolds for [settleMillis]; then, only if it is still not wholly in view, the least
     * scroll brings it there. Outside an expandable sheet, only the scroll.
     */
    suspend fun reveal(settleMillis: Long) {
        withFrameNanos { } // the part's place is known
        coroutineScope {
            val placed = bounds
            if (growth != null && placed != null && !growth.shows(placed)) launch { growth.grow() }
            if (settleMillis > 0) delay(settleMillis)
        }
        withFrameNanos { }
        requester.bringIntoView()
    }
}

/** A [SheetReveal] for the sheet the content is in. */
@Composable
fun rememberSheetReveal(): SheetReveal {
    val growth = LocalSheetGrowth.current
    return remember(growth) { SheetReveal(growth) }
}
