package com.suhel.llamabro.demo.designsystem.patterns.chat

import androidx.compose.foundation.gestures.Orientation
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The mic's touch as a state machine (D192), in pixels: 8 of slop, 120 to cancel, the lock 80 up and 36 wide. */
class MicGestureTest {
    private fun gesture(longPressMillis: Long = 400, rtl: Boolean = false) =
        MicGesture(
            MicLimits(longPressMillis, touchSlop = 8f, toCancel = 120f, toLock = 80f, lockRadius = 18f, rtl = rtl),
        )

    private val look = RecordingLook(RecordingState(emptyList(), "0:01", live = true), held = true, endRoom = 48.dp)

    private fun held(rtl: Boolean = false, start: Offset = Offset.Zero) =
        gesture(rtl = rtl).apply {
            down(0, start)
            timeout(started = true)
        }

    private fun assertOffset(x: Float, y: Float, mic: MicGesture) {
        assertEquals(x, mic.offset.x, 0f)
        assertEquals(y, mic.offset.y, 0f)
    }

    private fun MicGesture.move(x: Float = 0f, y: Float = 0f) = move(Offset(x, y))

    @Test fun aLiftBeforeTheTimeoutIsATap() {
        val mic = gesture()
        mic.down(1_000)
        assertEquals(MicEffect.Tap, mic.up(1_399))
        assertEquals(MicHold.Idle, mic.hold)
    }

    @Test fun aHoldReleasedIsARelease() {
        val mic = held()
        assertTrue(mic.isHeld)
        assertEquals(MicEffect.Release, mic.up(2_000))
        assertEquals(MicHold.Released, mic.hold)
        assertNull("the finger has lifted: nothing is left to take", mic.cancel())
        assertEquals(MicHold.Released, mic.hold)
    }

    @Test fun aLiftAfterTheTimeoutThatCouldNotRunIsNoTap() {
        val mic = gesture()
        mic.down(1_000)
        assertNull(mic.up(1_400))
        assertEquals(MicHold.Idle, mic.hold)
    }

    @Test fun thePersonsOwnTouchAndHoldDelayCounts() {
        val mic = gesture(longPressMillis = 1_000)
        mic.down(0)
        assertEquals(MicEffect.Tap, mic.up(999))
    }

    @Test fun aMovePastTheSlopBeforeTheTimeoutIsNeitherATapNorAHold() {
        val mic = gesture()
        mic.down(0)
        assertNull(mic.move(x = 5f))
        assertTrue(mic.hold is MicHold.Pending)
        assertNull(mic.move(x = 5f))
        assertEquals(MicHold.Idle, mic.hold)
        mic.timeout(started = true)
        assertEquals("an abandoned touch can't become a hold", MicHold.Idle, mic.hold)
        assertNull(mic.up(100))
    }

    @Test fun aHoldThatCouldOnlyAskForTheMicrophoneHoldsNothing() {
        val mic = gesture()
        mic.down(0)
        mic.timeout(started = false)
        assertFalse(mic.isHeld)
        assertNull(mic.move(x = -200f))
        assertNull(mic.up(1_000))
    }

    @Test fun slidingToTheStartDiscardsOnceAndTheLiftDoesNothing() {
        val mic = held()
        assertNull(mic.move(x = -119f))
        assertEquals(119f / 120f, mic.cancelProgress, 0.001f)
        assertEquals(MicEffect.Discard, mic.move(x = -1f))
        assertFalse(mic.isHeld)
        assertNull(mic.move(x = -50f))
        assertNull(mic.up(2_000))
        assertEquals(MicHold.Idle, mic.hold)
    }

    @Test fun theStartIsOnTheRightInARightToLeftLayout() {
        val mic = held(rtl = true)
        assertNull(mic.move(x = -300f))
        assertEquals(0f, mic.cancelProgress, 0f)
        assertEquals(MicEffect.Discard, mic.move(x = 420f))
    }

    @Test fun slidingTowardTheEndOrDownDoesNothing() {
        val mic = held()
        assertNull(mic.move(x = 300f, y = 300f))
        assertEquals(0f, mic.cancelProgress, 0f)
        assertEquals(0f, mic.lockProgress, 0f)
        assertEquals(MicEffect.Release, mic.up(2_000))
    }

    @Test fun slidingUpLocksAndTheLiftDoesNothing() {
        val mic = held()
        assertNull(mic.move(y = -79f))
        assertEquals(79f / 80f, mic.lockProgress, 0.001f)
        assertEquals(MicEffect.Lock, mic.move(y = -1f))
        assertFalse(mic.isHeld)
        assertNull("the rest of the touch can't cancel it", mic.move(x = -300f))
        assertNull(mic.cancel())
        assertNull(mic.up(2_000))
    }

    @Test fun theAxisHoldsThroughAWobbleAndIsChosenAgainWhereTheHoldBegan() {
        val mic = held()
        mic.move(x = -20f, y = -5f)
        assertEquals(Orientation.Horizontal, (mic.hold as MicHold.Held).axis)
        assertNull("up, on a slide that began sideways", mic.move(y = -100f))
        assertEquals(0f, mic.lockProgress, 0f)
        assertEquals(20f / 120f, mic.cancelProgress, 0.001f)
        // back to where it began, then up
        assertNull(mic.move(x = 20f, y = 105f))
        assertNull((mic.hold as MicHold.Held).axis)
        assertEquals(MicEffect.Lock, mic.move(y = -80f))
    }

    @Test fun theLockIsReachedWhereItIsWhereverOnTheMicTheTouchBegan() {
        for (startY in listOf(-24f, 0f, 24f)) {
            val mic = held(start = Offset(0f, startY))
            assertNull("from $startY", mic.move(y = -(79f + startY)))
            assertTrue(mic.lockProgress < 1f)
            assertEquals("from $startY", MicEffect.Lock, mic.move(y = -1f))
        }
    }

    @Test fun aFingerOnTheLockLocksWhateverAxisItsSlideBeganOn() {
        val mic = held()
        mic.move(x = -15f)
        assertEquals(Orientation.Horizontal, (mic.hold as MicHold.Held).axis)
        assertNull("beside the lock", mic.move(x = -10f, y = -90f))
        assertEquals(MicEffect.Lock, mic.move(x = 10f))
    }

    @Test fun aFingerThatDriftsAroundTheMicNeitherLocksNorCancels() {
        // from the corners of the 48 target, 40 in every direction: far more than the slop a still finger keeps within
        for (x in listOf(-24f, 24f)) {
            for (y in listOf(-24f, 24f)) {
                for (drift in listOf(Offset(-40f, 0f), Offset(0f, -40f), Offset(-28f, -28f), Offset(28f, -28f))) {
                    val mic = held(start = Offset(x, y))
                    assertNull("$x, $y by $drift", mic.move(drift))
                    assertEquals(MicEffect.Release, mic.up(2_000))
                }
            }
        }
    }

    @Test fun theMicFollowsTheFingerAlongItsSlide() {
        val sideways = held()
        sideways.move(x = -60f, y = -20f)
        assertOffset(-60f, 0f, sideways)
        val mirrored = held(rtl = true)
        mirrored.move(x = 60f)
        assertOffset(60f, 0f, mirrored)
        val up = held()
        up.move(x = -10f, y = -60f)
        assertOffset(0f, -60f, up)
    }

    @Test fun withNothingMoreToRecordThereIsNoLockToReach() {
        val mic = held()
        mic.move(Offset(0f, -60f))
        assertNull(mic.move(Offset(0f, -60f), canLock = false))
        assertOffset(0f, 0f, mic)
        assertEquals(MicEffect.Release, mic.up(2_000))
    }

    @Test fun aTouchTheSystemTakesInterruptsOnlyAHold() {
        assertEquals(MicEffect.Interrupted, held().cancel())
        val pending = gesture()
        pending.down(0)
        assertNull(pending.cancel())
        assertEquals(MicHold.Idle, pending.hold)
    }

    @Test fun aSecondFingersDiscardEndsTheHold() {
        val mic = held()
        mic.discard(look)
        assertFalse(mic.isHeld)
        assertEquals(look, mic.discarded)
        assertNull(mic.up(2_000))
    }

    @Test fun theNextRecordingForgetsTheDiscardedOne() {
        val mic = held()
        mic.discard(look)
        mic.up(1_000)
        mic.down(2_000)
        mic.timeout(started = true)
        assertNull(mic.discarded)
    }
}
