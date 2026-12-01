package com.suhel.llamabro.demo.ui.server

import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.suhel.llamabro.demo.designsystem.foundation.DemoTheme
import com.suhel.llamabro.demo.designsystem.foundation.ThemeMode
import com.suhel.llamabro.demo.server.ServerLog
import com.suhel.llamabro.demo.server.ServingState
import com.suhel.llamabro.demo.server.Thermal
import com.suhel.llamabro.demo.ui.clear
import com.suhel.llamabro.hub.HfModel
import com.suhel.llamabro.server.PairingRequest
import com.suhel.llamabro.server.ServerEvent
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import org.junit.After
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.util.Locale

/** What the Server page and the docked view say of the requests, from the server's own events to the screen. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35], qualifiers = "w411dp-h2400dp")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ServerRequestsTest {
    @get:Rule val rule = createComposeRule()

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val requests = ServerLog { NOON }
    private val qwen = HfModel.parse("unsloth/Qwen3.5-4B-GGUF:Q4_K_M")

    private val server =
        object : ServerControl {
            override val state = MutableStateFlow<ServingState>(ServingState.Serving(qwen, PORT, 2))
            override val served = MutableStateFlow<HfModel?>(qwen)
            override val log = requests.log
            override val key = MutableStateFlow<String?>("K7QM4RTX9HCD2WNB")
            override val busy = requests.busy
            override val pairing = MutableStateFlow<PairingRequest?>(null)

            override suspend fun start(model: HfModel, slots: Int) = Unit

            override suspend fun stop() = Unit

            override suspend fun renewKey() = Unit

            override fun answerPairing(request: PairingRequest, approved: Boolean) = Unit
        }

    private val vm by lazy {
        ServerViewModel(
            server,
            flowOf(emptyList()),
            PhoneFacts(flowOf(listOf("192.168.1.20")), flowOf(true), flowOf(Thermal(0))),
            scope,
            locale = Locale.US,
        )
    }

    @After fun stop() {
        vm.clear()
        scope.cancel()
    }

    private fun showPage() =
        rule.setContent {
            val page by vm.page.collectAsState()
            DemoTheme(ThemeMode.Light) { ServerContent(page, ServerActions(), 0, {}) }
        }

    private fun showDocked() =
        rule.setContent {
            val docked by vm.docked.collectAsState()
            DemoTheme(ThemeMode.Light) { DockedContent(docked as? Docked.Showing, onBack = {}) }
        }

    private fun assertShown(text: String) = rule.onNodeWithText(text, useUnmergedTree = true).assertExists()

    private fun assertNotShown(text: String) =
        rule.onAllNodesWithText(text, useUnmergedTree = true).assertCountEquals(0)

    private fun begin(id: Long) =
        requests.record(ServerEvent.RequestStarted(id, "192.168.1.12", "POST", "/v1/messages", "curl"))

    private fun answer(id: Long) {
        begin(id)
        requests.record(ServerEvent.RequestEnded(id, 200, 2_000, 10, 37))
    }

    private fun refuse(times: Int) =
        repeat(times) { requests.record(ServerEvent.Rejected("192.168.1.31", "/v1/models", 401, "no key")) }

    @Test fun theFirstRequestCountsOnThePageAsSoonAsItBegins() {
        showPage()
        rule.waitForIdle()
        rule.onAllNodesWithText("No requests yet", substring = true, useUnmergedTree = true).assertCountEquals(2)
        begin(1)
        rule.waitForIdle()
        assertShown("1 of 2 busy")
        assertNotShown("No requests yet")
        assertShown("No speed yet")
    }

    @Test fun theFirstRequestCountsInTheDockedViewAsSoonAsItBegins() {
        showDocked()
        rule.waitForIdle()
        assertShown("No requests yet")
        begin(1)
        rule.waitForIdle()
        assertShown("No speed yet")
        assertNotShown("No requests yet")
    }

    @Test fun aSpeedStaysOnThePageAfterManyRequestsWithoutOne() {
        showPage()
        answer(1)
        refuse(MORE_THAN_THE_LOG)
        rule.waitForIdle()
        assertShown("18.5 tok/s")
        assertNotShown("No speed yet")
    }

    @Test fun aSpeedStaysInTheDockedViewAfterManyRequestsWithoutOne() {
        showDocked()
        answer(1)
        refuse(MORE_THAN_THE_LOG)
        rule.waitForIdle()
        assertShown("18.5")
        assertNotShown("No speed yet")
    }

    private companion object {
        const val NOON = 1_795_000_000_000L
        const val PORT = 8080
        const val MORE_THAN_THE_LOG = 201
    }
}
