package com.suhel.llamabro.demo.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.isActive
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class ShutDownTest {
    private class Probe(private val onClear: () -> Unit = {}) : ViewModel() {
        /** Whether the scope was still active, at each time it was cleared. */
        val clearedWhileActive = mutableListOf<Boolean>()

        override fun onCleared() {
            clearedWhileActive += viewModelScope.isActive
            onClear()
        }
    }

    private val main = StandardTestDispatcher()

    @Before fun setUpMain() = Dispatchers.setMain(main)

    @Test fun everyViewModelIsClearedOnceAfterItsScopeIsCancelled() {
        val left = Probe()
        val cleared = Probe().apply { clear() }

        shutDown(main, listOf(left, cleared))

        assertEquals(listOf(false), left.clearedWhileActive)
        assertEquals("not cleared again", listOf(false), cleared.clearedWhileActive)
    }

    @After fun resetMain() = Dispatchers.resetMain()

    @Test fun aFailedClearStillClearsTheRestAndResetsMain() {
        val next = Probe()
        val failure =
            assertThrows(IllegalStateException::class.java) {
                shutDown(main, listOf(Probe { error("clearing failed") }, next))
            }
        assertEquals("clearing failed", failure.message)
        assertEquals("the next is cleared too", listOf(false), next.clearedWhileActive)

        // with Main reset, there is none on the JVM to dispatch to
        assertThrows(IllegalStateException::class.java) { Dispatchers.Main.immediate.isDispatchNeeded(main) }
    }
}
