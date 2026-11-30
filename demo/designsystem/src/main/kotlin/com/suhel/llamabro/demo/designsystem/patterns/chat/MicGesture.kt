package com.suhel.llamabro.demo.designsystem.patterns.chat

import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.AwaitPointerEventScope
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerId
import androidx.compose.ui.input.pointer.PointerInputScope
import androidx.compose.ui.input.pointer.changedToUpIgnoreConsumed
import androidx.compose.ui.input.pointer.positionChangeIgnoreConsumed
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalViewConfiguration
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.center
import androidx.compose.ui.unit.toOffset
import com.suhel.llamabro.demo.designsystem.foundation.DemoSize
import kotlin.math.abs

/** What the finger on the message bar's mic is doing (D192). */
internal sealed interface MicHold {
    /** No finger, or one whose touch means nothing here. */
    data object Idle : MicHold

    /** Down at [downAtMillis], [start] from the mic's centre, and moved by [drag]: not yet a tap or a hold. */
    data class Pending(val downAtMillis: Long, val start: Offset, val drag: Offset = Offset.Zero) : MicHold

    /** Held: the recording is the finger's. It slid by [drag], which counts along [axis] (null while it stays put). */
    data class Held(val start: Offset, val drag: Offset = Offset.Zero, val axis: Orientation? = null) : MicHold

    /** Slid up, or slid away: the recording goes on or is gone, and the rest of the touch does nothing. */
    data object Spent : MicHold

    /** Lifted: the recording it held is being sent or dropped. */
    data object Released : MicHold
}

/** What a touch on the mic came to. */
internal enum class MicEffect {
    /** Lifted before the long-press timeout. */
    Tap,

    /** Lifted after it. */
    Release,

    /** Slid toward the start: the recording is thrown away. */
    Discard,

    /** Slid up: the recording goes on without the finger. */
    Lock,

    /** The system took the touch: a back gesture, a dialog, a rotation. */
    Interrupted,
}

/**
 * The gesture's time and distances, in pixels, and whether the start is on the right. The lock is drawn from the same
 * [toLock] and [lockRadius]: its near edge [toLock] above the mic's centre, as wide as two of the radius.
 */
@Immutable
internal data class MicLimits(
    val longPressMillis: Long,
    val touchSlop: Float,
    val toCancel: Float,
    val toLock: Float,
    val lockRadius: Float,
    val rtl: Boolean,
)

/**
 * The touch on the mic as a state machine (D192), apart from Compose's pointer events so that its rules are tested on
 * their own. A slide counts toward the start or up, whichever of the two leaves the touch slop further first, and keeps
 * that axis until it comes back within the slop: a diagonal wobble neither cancels nor locks. Whatever the axis, a
 * finger that reaches the lock locks, so that lifting it there never sends.
 *
 * Where the finger is counts from the mic's centre, so the lock is reached where it is drawn wherever on the mic the
 * touch began. From there, movement comes in as distances between events, never as positions: a bar that moves under
 * a still finger is no slide.
 */
@Stable
internal class MicGesture(val limits: MicLimits) {
    var hold: MicHold by mutableStateOf(MicHold.Idle)
        private set

    /** The last recording thrown away, as the bar showed it, for as long as the bar says so ([forget]). */
    var discarded: RecordingLook? by mutableStateOf(null)
        private set

    /** A finger holds the recording. */
    val isHeld: Boolean by derivedStateOf { hold is MicHold.Held }

    /** How far the slide has come toward cancelling, 0 to 1: it cancels at 1. */
    val cancelProgress: Float
        get() = heldAlong(Orientation.Horizontal)?.let { (toStart(it.drag) / limits.toCancel).coerceAtMost(1f) } ?: 0f

    /** How far the slide up has come toward the lock's near edge, 0 to 1: it locks at 1. */
    val lockProgress: Float
        get() =
            heldAlong(Orientation.Vertical)?.let { (up(it.drag) / (limits.toLock + it.start.y)).coerceAtMost(1f) }
                ?: 0f

    /** Where the mic has followed the finger to, along the slide's axis. */
    val offset: Offset
        get() {
            val toStart = cancelProgress * limits.toCancel
            val up = heldAlong(Orientation.Vertical)?.let { up(it.drag) } ?: 0f
            return Offset(if (limits.rtl) toStart else -toStart, -up)
        }

    /** A finger came down [start] from the mic's centre. */
    fun down(atMillis: Long, start: Offset = Offset.Zero) {
        hold = MicHold.Pending(atMillis, start)
    }

    /** The long-press timeout came, and a recording [started] or couldn't (the microphone must be allowed first). */
    fun timeout(started: Boolean) {
        val was = hold as? MicHold.Pending ?: return
        hold = if (started) MicHold.Held(was.start) else MicHold.Idle
        if (started) forget()
    }

    /**
     * The finger moved [by] since the last event. Past the slop before the timeout, the touch is the drawer's. Once
     * there is nothing more to record ([canLock] is false), there is no lock to reach.
     */
    fun move(by: Offset, canLock: Boolean = true): MicEffect? {
        when (val now = hold) {
            is MicHold.Pending -> {
                val drag = now.drag + by
                hold = if (drag.getDistance() > limits.touchSlop) MicHold.Idle else now.copy(drag = drag)
            }

            is MicHold.Held -> {
                val drag = now.drag + by
                val held = now.copy(drag = drag, axis = axisOf(drag, now.axis, canLock))
                hold = held
                val effect =
                    when {
                        canLock && reachesLock(held) -> MicEffect.Lock
                        cancelProgress >= 1f -> MicEffect.Discard
                        else -> null
                    }
                if (effect != null) hold = MicHold.Spent
                return effect
            }

            MicHold.Idle, MicHold.Spent, MicHold.Released -> {
                Unit
            }
        }
        return null
    }

    /**
     * The finger lifted at [atMillis], by the event's own time: a main thread too busy to run the timeout doesn't
     * turn a hold into a tap.
     */
    fun up(atMillis: Long): MicEffect? {
        val was = hold
        hold = if (was is MicHold.Held) MicHold.Released else MicHold.Idle
        return when (was) {
            is MicHold.Pending -> MicEffect.Tap.takeIf { atMillis - was.downAtMillis < limits.longPressMillis }
            is MicHold.Held -> MicEffect.Release
            MicHold.Idle, MicHold.Spent, MicHold.Released -> null
        }
    }

    /** The touch was taken away; nothing happens once the finger has lifted. */
    fun cancel(): MicEffect? {
        val was = hold
        if (was == MicHold.Released) return null
        hold = MicHold.Idle
        return MicEffect.Interrupted.takeIf { was is MicHold.Held }
    }

    /** A recording, shown as [look], was thrown away; a finger still holding it has nothing left to do. */
    fun discard(look: RecordingLook) {
        if (isHeld) hold = MicHold.Spent
        discarded = look
    }

    /** The bar no longer says that a recording was thrown away. */
    fun forget() {
        discarded = null
    }

    private fun toStart(drag: Offset) = (if (limits.rtl) drag.x else -drag.x).coerceAtLeast(0f)

    private fun up(drag: Offset) = (-drag.y).coerceAtLeast(0f)

    private fun reachesLock(held: MicHold.Held): Boolean {
        val at = held.start + held.drag
        return at.y <= -limits.toLock && (held.axis == Orientation.Vertical || abs(at.x) <= limits.lockRadius)
    }

    private fun axisOf(drag: Offset, was: Orientation?, canLock: Boolean): Orientation? {
        val toStart = toStart(drag)
        val up = if (canLock) up(drag) else 0f
        val now = was.takeUnless { it == Orientation.Vertical && !canLock }
        return when {
            maxOf(toStart, up) <= limits.touchSlop -> null
            now != null -> now
            toStart >= up -> Orientation.Horizontal
            else -> Orientation.Vertical
        }
    }

    private fun heldAlong(axis: Orientation): MicHold.Held? = (hold as? MicHold.Held)?.takeIf { it.axis == axis }
}

/** The bar's [MicGesture], with the long-press timeout and touch slop the person's settings give. */
@Composable
internal fun rememberMicGesture(): MicGesture {
    val touch = LocalViewConfiguration.current
    val density = LocalDensity.current
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    return remember(touch, density, rtl) {
        with(density) {
            MicGesture(
                MicLimits(
                    longPressMillis = touch.longPressTimeoutMillis,
                    touchSlop = touch.touchSlop,
                    toCancel = DemoSize.slideToCancel.toPx(),
                    toLock = DemoSize.slideToLock.toPx(),
                    lockRadius = DemoSize.barCircle.toPx() / 2,
                    rtl = rtl,
                ),
            )
        }
    }
}

/**
 * Feeds [gesture] the touches of the mic's slot while it [showsMic], and tells [onEffect] what they come to. At the
 * long-press timeout [onHold] starts a recording and says whether one started. [presses] shows the touch on the mic.
 * A touch that comes while it [ignores] them does nothing, and a slide up locks only while it [canLock].
 *
 * It reads the initial pass, before the mic's own clickable, which is left its semantics and keys: the down is
 * consumed, and the rest of the touch once it is a hold, so that the drawer never takes it over. Whatever ends this
 * early (the bar leaving the screen) ends the hold as the system taking the touch does.
 */
internal suspend fun PointerInputScope.detectMicGesture(
    gesture: MicGesture,
    showsMic: () -> Boolean,
    ignores: () -> Boolean,
    canLock: () -> Boolean,
    presses: MutableInteractionSource,
    onHold: () -> Boolean,
    onEffect: (MicEffect) -> Unit,
) = awaitEachGesture {
    val down = awaitFirstDown(pass = PointerEventPass.Initial)
    if (!showsMic()) return@awaitEachGesture
    // also when it is ignored, or the mic's clickable would take it
    down.consume()
    if (ignores()) return@awaitEachGesture
    gesture.down(down.uptimeMillis, start = down.position - size.center.toOffset())
    val press = PressInteraction.Press(down.position)
    presses.tryEmit(press)
    try {
        var end: PressInteraction = PressInteraction.Cancel(press)
        try {
            withTimeoutOrNull(gesture.limits.longPressMillis) {
                follow(down.id, gesture, canLock) { effect ->
                    if (effect == MicEffect.Tap) end = PressInteraction.Release(press)
                    onEffect(effect)
                }
            }
        } finally {
            presses.tryEmit(end)
        }
        if (gesture.hold is MicHold.Pending) {
            gesture.timeout(started = onHold())
            follow(down.id, gesture, canLock, onEffect)
        }
    } finally {
        gesture.cancel()?.let(onEffect)
    }
}

/** Takes the events of the finger [id] until it lifts or its touch means nothing here. */
private suspend fun AwaitPointerEventScope.follow(
    id: PointerId,
    gesture: MicGesture,
    canLock: () -> Boolean,
    onEffect: (MicEffect) -> Unit,
) {
    while (gesture.hold != MicHold.Idle && gesture.hold != MicHold.Released) {
        val change = awaitPointerEvent(PointerEventPass.Initial).changes.firstOrNull { it.id == id }
        val isHold = gesture.hold !is MicHold.Pending
        val effect =
            when {
                // Compose reports a touch the system took as a finger lifted by an event already consumed
                change == null || (change.changedToUpIgnoreConsumed() && change.isConsumed) -> {
                    gesture.cancel()
                }

                // a lift can be somewhere else than the last move: on the lock, it has locked
                change.changedToUpIgnoreConsumed() -> {
                    val slid = gesture.move(change.positionChangeIgnoreConsumed(), canLock())
                    gesture.up(change.uptimeMillis) ?: slid
                }

                else -> {
                    gesture.move(change.positionChangeIgnoreConsumed(), canLock())
                }
            }
        if (isHold || effect != null) change?.consume()
        effect?.let(onEffect)
    }
}
