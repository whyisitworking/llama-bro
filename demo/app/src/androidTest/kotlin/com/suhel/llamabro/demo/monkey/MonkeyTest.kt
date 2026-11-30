package com.suhel.llamabro.demo.monkey

import android.os.ParcelFileDescriptor
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.test.platform.app.InstrumentationRegistry
import com.suhel.llamabro.demo.journey.Journey
import com.suhel.llamabro.demo.journey.Robot
import com.suhel.llamabro.demo.models.Catalog
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import leakcanary.LeakCanary
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds
import kotlin.time.measureTime

/**
 * Random taps, swipes and keys at the whole app (the system's `monkey`, restricted to this app), over a fake engine and
 * hub with models on the phone. A crash of this app ends the instrumentation, and its main thread is timed throughout,
 * so passing means no crash and no freeze. Another app's crash (the launcher's, say) is ignored. The seeds are fixed, so
 * a failure can be replayed.
 */
@OptIn(ExperimentalTestApi::class)
class MonkeyTest : Journey() {
    private val swift = Catalog.picks[0].key
    private val deep = Catalog.picks[2].key

    private val robot = Robot()
    private val instrumentation = InstrumentationRegistry.getInstrumentation()

    @After fun putThePhoneBack() {
        robot.restoreSystem()
        LeakCanary.showLeakDisplayActivityLauncherIcon(true)
    }

    private fun monkey(seed: Int) {
        onPhone(swift, deep)
        repeat(REPLIES) { world.engine.reply { content("A short reply, number $it.") } }
        see("What's on your mind?")
        send("hello")
        see("A short reply", substring = true)

        // monkey -p also launches LeakCanary's launcher alias and taps "Dump Heap Now": tens of megabytes per dump in
        // Downloads, and leaks are already checked by TestAppRule
        LeakCanary.showLeakDisplayActivityLauncherIcon(false)
        val packageName = instrumentation.targetContext.packageName
        val command =
            "monkey -p $packageName -s $seed --throttle $THROTTLE_MILLIS --pct-syskeys 0 --pct-appswitch 0 " +
                // a keyboard-lid flip is meaningless on a phone, and the emulator refuses to inject it: monkey then
                // aborts the run
                "--pct-anyevent 0 --pct-nav 0 --pct-majornav 0 --pct-trackball 0 --pct-flip 0 " +
                "--ignore-security-exceptions --ignore-crashes $EVENTS"
        val (output, longestWait) = timingTheMainThread { shell(command) }

        assertTrue("the main thread took $longestWait to answer", longestWait < FROZEN)
        assertTrue("monkey stopped early:\n${output.takeLast(TAIL)}", output.contains("Events injected: $EVENTS"))
    }

    private fun shell(command: String): String =
        ParcelFileDescriptor
            .AutoCloseInputStream(instrumentation.uiAutomation.executeShellCommand(command))
            .use { String(it.readBytes()) }

    /**
     * What [block] returns, and the longest the main thread took to answer meanwhile: monkey's output doesn't report
     * this app's freezes (F204). The last question is waited for, so a freeze at the end counts too.
     */
    private fun <T> timingTheMainThread(block: () -> T): Pair<T, Duration> =
        runBlocking(Dispatchers.IO) {
            val running = AtomicBoolean(true)
            val longestWait =
                async {
                    var longest = Duration.ZERO
                    while (running.get()) {
                        longest = maxOf(longest, measureTime { instrumentation.runOnMainSync {} })
                        delay(PULSE)
                    }
                    longest
                }
            val value =
                try {
                    block()
                } finally {
                    running.set(false)
                }
            value to longestWait.await()
        }

    @Test fun seedOne() = monkey(1)

    @Test fun seedTwo() = monkey(2)

    @Test fun seedThree() = monkey(3)

    private companion object {
        const val EVENTS = 10_000
        const val THROTTLE_MILLIS = 25
        const val REPLIES = 200
        const val TAIL = 1_500
        val PULSE = 500.milliseconds

        /** Android calls an app that takes this long over an input event not responding. */
        val FROZEN = 5.seconds
    }
}
