package com.suhel.llamabro.demo.journey

import android.os.Looper
import androidx.activity.ComponentActivity
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.yield
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import java.util.concurrent.CopyOnWriteArraySet
import java.util.concurrent.atomic.AtomicInteger

/**
 * A state that a background thread keeps setting, as it does the microphone's level, is drawn on the main thread in a
 * journey, as it is in the app (F256). With Compose's own default the setting thread sometimes draws it, and a view
 * refuses that.
 */
class JourneyClockTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>(journeyClock())

    @Test fun aStateSetInTheBackgroundIsDrawnOnTheMainThread() {
        val level = MutableStateFlow(0)
        val drawn = AtomicInteger()
        val drawnBy = CopyOnWriteArraySet<Boolean>()
        compose.setContent {
            val now by level.collectAsState()
            Drawn(now) {
                drawnBy += Looper.myLooper() == Looper.getMainLooper()
                drawn.set(it)
            }
        }
        val background = CoroutineScope(Dispatchers.Default)
        try {
            background.launch {
                // a new level as soon as the last one is drawn: each frame is one chance for the race
                while (isActive) if (level.value == drawn.get()) level.value++ else yield()
            }
            // the race is between the clock moving on and the background thread asking it for a frame
            repeat(FRAMES) { compose.mainClock.advanceTimeByFrame() }
        } finally {
            background.cancel()
        }
        assertEquals("drawn on the main thread, every time", setOf(true), drawnBy.toSet())
        assertTrue("only ${drawn.get()} levels were drawn", drawn.get() > FRAMES / 10)
    }

    /** Reads [level] while composing, so that a new one composes it again. */
    @Composable
    private fun Drawn(level: Int, onDrawn: (Int) -> Unit) = SideEffect { onDrawn(level) }

    private companion object {
        const val FRAMES = 5_000
    }
}
