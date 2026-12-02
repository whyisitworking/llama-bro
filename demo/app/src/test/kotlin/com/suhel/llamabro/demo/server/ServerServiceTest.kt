package com.suhel.llamabro.demo.server

import android.app.Notification
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Looper
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.suhel.llamabro.demo.MainActivity
import com.suhel.llamabro.demo.ServerService
import com.suhel.llamabro.demo.ServingFeed
import com.suhel.llamabro.demo.keepServing
import com.suhel.llamabro.demo.models.Names
import com.suhel.llamabro.hub.HfModel
import com.suhel.llamabro.server.PairingRequest
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.Shadows.shadowOf
import org.robolectric.android.controller.ServiceController
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowPowerManager
import org.robolectric.util.ReflectionHelpers
import java.time.Duration

/** The service that keeps serving alive (docs/design/server.md §3): its notification, its locks, and its life. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35])
class ServerServiceTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val model = HfModel.parse("unsloth/Qwen3.5-0.8B-GGUF:Q4_K_M")
    private val state = MutableStateFlow<ServingState>(ServingState.Serving(model, 8080, 2))
    private val served = MutableStateFlow<HfModel?>(model)
    private val network = NetworkState().apply { setAddresses(listOf("192.168.1.20")) }
    private var stops = 0
    private val pairing = MutableStateFlow<PairingRequest?>(null)
    private val inFront = MutableStateFlow(false)
    private val answers = mutableListOf<Pair<PairingRequest, Boolean>>()
    private lateinit var controller: ServiceController<ServerService>

    @Before fun feed() {
        network.setCharging(true)
        ServerService.feedOf = {
            ServingFeed(
                state,
                served,
                network,
                stop = {
                    stops++
                    served.value = null
                    state.value = ServingState.Off
                },
                pairing = pairing,
                inFront = inFront,
                answerPairing = { request, approved ->
                    answers += request to approved
                    pairing.value = null
                },
            )
        }
    }

    @After fun reset() {
        ServerService.feedOf = null
    }

    private fun running(): ServerService {
        controller = Robolectric.buildService(ServerService::class.java, Intent(context, ServerService::class.java))
        controller.create().startCommand(0, 1)
        return controller.get()
    }

    private fun idle() = shadowOf(Looper.getMainLooper()).idle()

    /** Past the time Off must last to end the service. */
    private fun settle() = shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(ServerService.SETTLE_MILLIS + 1))

    private fun Notification.title() = extras.getCharSequence(Notification.EXTRA_TITLE).toString()

    private fun Notification.text() = extras.getCharSequence(Notification.EXTRA_TEXT).toString()

    /** What the shade shows: the foreground one, and each update posted over it under the same id. */
    private fun shown(): Notification =
        shadowOf(context.getSystemService(NotificationManager::class.java))
            .allNotifications
            .last()
            .also { assertEquals(1, shadowOf(context.getSystemService(NotificationManager::class.java)).size()) }

    private val manager get() = shadowOf(context.getSystemService(NotificationManager::class.java))

    private fun asking(): Notification? = manager.allNotifications.firstOrNull { it.channelId == "pairing" }

    @Test fun backgroundShowsNotificationActions() {
        val service = running()
        val mac = PairingRequest("4821", "192.168.1.12", "Mozilla/5.0 (Macintosh) Chrome/131.0.0.0")
        pairing.value = mac
        idle()
        val note = asking()!!
        assertEquals("Pair a computer? Code 4821", note.title())
        assertEquals("192.168.1.12\u00A0· Mac\u00A0· Chrome asks for the key", note.text())
        assertEquals(listOf("Approve", "Deny"), note.actions.map { it.title.toString() })
        assertEquals(
            NotificationManager.IMPORTANCE_HIGH,
            context.getSystemService(NotificationManager::class.java).getNotificationChannel("pairing").importance,
        )
        // Approve, delivered to the service as Android would; the request answered goes away, and its notification
        controller.get().onStartCommand(shadowOf(note.actions[0].actionIntent).savedIntent, 0, 4)
        idle()
        assertEquals(listOf(mac to true), answers)
        assertNull(asking())

        // Deny answers the one it was posted for
        val pc = PairingRequest("0937", "192.168.1.31", null)
        pairing.value = pc
        idle()
        controller.get().onStartCommand(shadowOf(asking()!!.actions[1].actionIntent).savedIntent, 0, 5)
        idle()
        assertEquals(listOf(mac to true, pc to false), answers)
        assertFalse(shadowOf(service).isStoppedBySelf)
    }

    @Test fun approveActionRequiresUnlock() {
        running()
        pairing.value = PairingRequest("4821", "192.168.1.12", null)
        idle()
        val (approve, deny) = asking()!!.actions.toList()
        // from Android 12 the system asks for the unlock before Approve reaches the service; Deny needs none
        assertTrue(approve.isAuthenticationRequired)
        assertFalse(deny.isAuthenticationRequired)
        assertTrue(shadowOf(approve.actionIntent).isServiceIntent)
    }

    @Test fun approveActionOpensTheAppBeforeAndroid12() {
        // the build's Robolectric runtimes are 35 and 36 only, so Android 11 is the version the code reads
        val sdk = Build.VERSION.SDK_INT
        ReflectionHelpers.setStaticField(Build.VERSION::class.java, "SDK_INT", Build.VERSION_CODES.R)
        val (approve, deny) =
            try {
                running()
                pairing.value = PairingRequest("4821", "192.168.1.12", null)
                idle()
                asking()!!.actions.toList()
            } finally {
                ReflectionHelpers.setStaticField(Build.VERSION::class.java, "SDK_INT", sdk)
            }
        // no unlock flag before 12: Approve opens the app, so the keyguard asks first and the dialog answers
        assertTrue(shadowOf(approve.actionIntent).isActivityIntent)
        assertEquals(MainActivity::class.java.name, shadowOf(approve.actionIntent).savedIntent.component?.className)
        assertTrue(shadowOf(deny.actionIntent).isServiceIntent)
    }

    @Test fun lockScreenVersionHidesCodeAndAddress() {
        running()
        pairing.value = PairingRequest("4821", "192.168.1.12", "Mozilla/5.0 (Macintosh) Chrome/131.0.0.0")
        idle()
        val note = asking()!!
        assertEquals(Notification.VISIBILITY_PRIVATE, note.visibility)
        val public = note.publicVersion!!
        assertEquals("A device wants to pair", public.title())
        val shown = listOfNotNull(public.title(), public.extras.getCharSequence(Notification.EXTRA_TEXT)?.toString())
        shown.forEach { assertFalse(it, "4821" in it || "192.168" in it || "Mac" in it) }
        assertEquals(listOf("Deny"), public.actions.map { it.title.toString() })
    }

    @Test fun denyStillWorksFromLockScreen() {
        running()
        val mac = PairingRequest("4821", "192.168.1.12", null)
        pairing.value = mac
        idle()
        val deny = asking()!!.publicVersion!!.actions.single()
        assertFalse(deny.isAuthenticationRequired)
        controller.get().onStartCommand(shadowOf(deny.actionIntent).savedIntent, 0, 7)
        idle()
        assertEquals(listOf(mac to false), answers)
        assertNull(asking())
    }

    @Test fun inFrontTheDialogAsksNotTheNotification() {
        running()
        inFront.value = true
        pairing.value = PairingRequest("4821", "192.168.1.12", null)
        idle()
        assertNull(asking())
        // leaving the app with the question open posts it
        inFront.value = false
        idle()
        assertNotNull(asking())
        // a stale action, for a request no longer asked, answers nothing
        val stale = asking()!!.actions[0].actionIntent
        pairing.value = PairingRequest("0937", "192.168.1.31", null)
        idle()
        controller.get().onStartCommand(shadowOf(stale).savedIntent, 0, 6)
        idle()
        assertTrue(answers.isEmpty())
    }

    @Test fun runsForAsLongAsServing() =
        runTest(StandardTestDispatcher()) {
            // the Server page is in front when serving starts: that is when the service is asked for
            state.value = ServingState.Off
            val gate = MutableStateFlow<ServingState>(ServingState.Off)
            val watcher = launch { keepServing(context, gate) }
            testScheduler.advanceUntilIdle()
            assertNull(shadowOf(context as android.app.Application).nextStartedService)

            gate.value = ServingState.Starting(model)
            testScheduler.advanceUntilIdle()
            val started = shadowOf(context as android.app.Application).nextStartedService
            assertEquals(ServerService::class.java.name, started.component?.className)
            watcher.cancel()

            state.value = ServingState.Serving(model, 8080, 2)
            val service = running()
            idle()
            assertNotNull(shown())
            assertFalse(shadowOf(service).isStoppedBySelf)

            // going to the background changes nothing: the service is already running
            idle()
            assertFalse(shadowOf(service).isStoppedBySelf)

            state.value = ServingState.Off
            settle()
            assertTrue(shadowOf(service).isStoppedBySelf)
        }

    @Test fun restartKeepsTheServiceRunning() {
        val service = running()
        // a restart: Off, then Starting a moment later, as ServerMode.start does after a stop
        state.value = ServingState.Off
        idle()
        state.value = ServingState.Starting(model)
        settle()
        assertFalse(shadowOf(service).isStoppedBySelf)
        state.value = ServingState.Serving(model, 8080, 2)
        settle()
        assertFalse(shadowOf(service).isStoppedBySelf)
        // and an Off that stays ends it
        state.value = ServingState.Off
        settle()
        assertTrue(shadowOf(service).isStoppedBySelf)
    }

    @Test fun failedEndsIt() {
        val service = running()
        state.value = ServingState.Failed(ServingFailure.NoPort)
        settle()
        assertTrue(shadowOf(service).isStoppedBySelf)
    }

    @Test fun stopActionStopsServing() {
        val service = running()
        val stop = shown().actions.single()
        assertEquals("Stop", stop.title.toString())
        // the action's intent, delivered to the service as Android would
        controller.get().onStartCommand(shadowOf(stop.actionIntent).savedIntent, 0, 3)
        settle()
        assertEquals(1, stops)
        assertEquals(ServingState.Off, state.value)
        assertTrue(shadowOf(service).isStoppedBySelf)
    }

    @Test fun locksAreHeldWhileServingAndReleasedOnStop() {
        val service = running()
        val wake = ShadowPowerManager.getLatestWakeLock()
        assertNotNull(wake)
        assertTrue(wake.isHeld)
        val wifiLock = service.wifiLock!!
        assertTrue(wifiLock.isHeld)

        state.value = ServingState.Off
        idle()
        controller.destroy()
        assertFalse(wake.isHeld)
        assertFalse(wifiLock.isHeld)
    }

    @Test fun locksAreReleasedWhenTheServiceIsDestroyed() {
        running()
        val wake = ShadowPowerManager.getLatestWakeLock()
        assertTrue(wake.isHeld)
        controller.destroy()
        assertFalse(wake.isHeld)
    }

    @Test fun notificationNamesModelAndUrl() {
        val service = running()
        val note = shown()
        assertEquals("Serving ${Names.of(model)} on http://192.168.1.20:8080", note.title())
        assertTrue(note.flags and Notification.FLAG_ONGOING_EVENT != 0)
        assertTrue(note.flags and Notification.FLAG_NO_CLEAR != 0)
        assertEquals("Charging", note.text())
    }

    @Test fun notChargingIsShown() {
        val service = running()
        network.setCharging(false)
        idle()
        assertEquals("Not charging", shown().text())
        network.setCharging(true)
        idle()
        assertEquals("Charging", shown().text())
    }

    @Test fun wifiLostShowsOfflineAndRecovers() {
        val service = running()
        network.setAddresses(emptyList())
        idle()
        assertEquals("Serving ${Names.of(model)}, not on Wi-Fi", shown().title())
        // the server keeps running: nothing stopped it
        assertFalse(shadowOf(service).isStoppedBySelf)
        assertEquals(0, stops)
        network.setAddresses(listOf("10.0.0.7"))
        idle()
        assertEquals("Serving ${Names.of(model)} on http://10.0.0.7:8080", shown().title())
    }

    @Test fun loadingShowsTheModelBeforeItServes() {
        state.value = ServingState.Starting(model, 0.4f)
        val service = running()
        assertEquals("Loading ${Names.of(model)}", shown().title())
        state.value = ServingState.Serving(model, 8080, 1)
        idle()
        assertEquals("Serving ${Names.of(model)} on http://192.168.1.20:8080", shown().title())
    }
}
