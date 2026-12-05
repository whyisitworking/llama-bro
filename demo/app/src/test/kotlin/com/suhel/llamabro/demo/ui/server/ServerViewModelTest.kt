package com.suhel.llamabro.demo.ui.server

import androidx.lifecycle.ViewModel
import com.suhel.llamabro.demo.models.Catalog
import com.suhel.llamabro.demo.models.LibraryModel
import com.suhel.llamabro.demo.server.LogLine
import com.suhel.llamabro.demo.server.RequestLog
import com.suhel.llamabro.demo.server.ServingFailure
import com.suhel.llamabro.demo.server.ServingState
import com.suhel.llamabro.demo.server.Thermal
import com.suhel.llamabro.demo.text.english
import com.suhel.llamabro.demo.ui.keepAlive
import com.suhel.llamabro.demo.ui.models.ModelEntry
import com.suhel.llamabro.demo.ui.models.text
import com.suhel.llamabro.demo.ui.shutDown
import com.suhel.llamabro.hub.HfModel
import com.suhel.llamabro.server.PairingRequest
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.IOException
import java.time.LocalDateTime
import java.time.ZoneOffset
import java.util.Locale

/** The Server page's state (docs/design/server.md §3) over a fake server mode, and what its buttons do. */
@OptIn(ExperimentalCoroutinesApi::class)
class ServerViewModelTest {
    private val main = UnconfinedTestDispatcher()
    private val background = CoroutineScope(SupervisorJob() + main)
    private val viewModels = mutableListOf<ViewModel>()

    @Before fun setUp() = Dispatchers.setMain(main)

    @After fun tearDown() {
        background.cancel()
        shutDown(main, viewModels)
    }

    private val qwen = HfModel.parse("unsloth/Qwen3.5-4B-GGUF:Q4_K_M")
    private val gemma = HfModel.parse("unsloth/gemma-3-4b-it-qat-GGUF:Q4_K_M")
    private val library =
        MutableStateFlow(
            listOf(
                LibraryModel(qwen, "Qwen3.5 4B", 2_740_000_000, lastUsed = null, isDefault = false),
                LibraryModel(gemma, "Gemma 3 4B", 3_341_145_472, lastUsed = null, isDefault = true),
            ),
        )
    private val server = FakeServer()
    private val addresses = MutableStateFlow(listOf("192.168.1.20"))
    private val charging = MutableStateFlow(true)
    private val thermal = MutableStateFlow<Thermal?>(Thermal(status = 1))

    private class FakeServer : ServerControl {
        override val state = MutableStateFlow<ServingState>(ServingState.Off)
        override val log = MutableStateFlow(RequestLog())
        override val key = MutableStateFlow<String?>("K7QM4RTX9HCD2WNB")
        override val pairing = MutableStateFlow<PairingRequest?>(null)
        val answers = mutableListOf<Pair<PairingRequest, Boolean>>()
        val started = mutableListOf<Pair<HfModel, Int>>()
        var stops = 0
        var keyFails = false

        override suspend fun start(model: HfModel, slots: Int) {
            started += model to slots
        }

        override suspend fun stop() {
            stops++
        }

        override fun answerPairing(request: PairingRequest, approved: Boolean) {
            answers += request to approved
        }

        override suspend fun setKey(key: String) {
            if (keyFails) throw IOException("settings")
            this.key.value = key
        }
    }

    private fun viewModel(): ServerViewModel =
        ServerViewModel(
            server,
            library,
            PhoneFacts(addresses, charging, thermal),
            background,
            zone = ZoneOffset.UTC,
            locale = Locale.US,
        ).also(viewModels::add)

    private fun ServerViewModel.page(): ServerPage? = page.keepAlive(background).value

    private fun serving(slots: Int = 2) {
        server.state.value = ServingState.Serving(qwen, 8080, slots)
    }

    private val noon = LocalDateTime.of(2026, 11, 26, 12, 4, 51).toInstant(ZoneOffset.UTC).toEpochMilli()

    /** A request answered after another was turned away. */
    private val answered =
        RequestLog(
            listOf(
                LogLine(noon, "192.168.1.12", "POST", "/v1/messages", 200, 14_100, 1_912, 233),
                LogLine(noon - 1_000, "192.168.1.12", null, "/v1/models", 401, null, null, null),
            ),
            asked = true,
            tokensPerSecond = 16.52,
        )

    private val grouped = "K7QM-4RTX-9HCD-2WNB"

    // as many dots as the key has characters, in its groups
    private val hidden = "••••-••••-••••-••••"

    @Test fun aPairingRequestBecomesTheApproval() {
        val vm = viewModel()
        val approval = vm.approval.keepAlive(background)
        assertNull(approval.value)
        val mac = PairingRequest("4821", "192.168.1.12", "Mozilla/5.0 (Macintosh) Chrome/131.0.0.0 Safari/537.36")
        server.pairing.value = mac
        assertEquals(Approval("4821", "192.168.1.12\u00A0· Mac\u00A0· Chrome", mac), approval.value)
        vm.approvePairing(mac)
        vm.denyPairing(mac)
        assertEquals(listOf(mac to true, mac to false), server.answers)
        // an agent it can't name leaves the address alone
        server.pairing.value = PairingRequest("0937", "192.168.1.31", null)
        assertEquals("192.168.1.31", approval.value?.client)
        server.pairing.value = null
        assertNull(approval.value)
    }

    @Test fun offShowsDownloadedModels() {
        val off = viewModel().page() as ServerPage.Off
        assertEquals(listOf("Qwen3.5 4B", "Gemma 3 4B"), off.models.map { it.name })
        assertEquals(
            listOf("Q4_K_M\u00A0· 2.7\u00A0GB", "Q4_K_M\u00A0· 3.3\u00A0GB"),
            off.models.map { it.detail.english },
        )
        // the model for new chats is chosen until the person picks another
        assertEquals(gemma, off.chosen)
        assertEquals(1, off.slots)
        assertEquals(listOf(1, 2, 4), off.slotChoices)
    }

    @Test fun theLibrarysEmbedderIsNotOfferedToServe() {
        library.value = library.value + LibraryModel(Catalog.embedder.key, "BGE Small", 36_685_152, null, false)
        val off = viewModel().page() as ServerPage.Off
        assertEquals(listOf("Qwen3.5 4B", "Gemma 3 4B"), off.models.map { it.name })
    }

    @Test fun offStartsTheChosenModelWithTheChosenSlots() {
        val vm = viewModel()
        vm.choose(qwen)
        vm.setSlots(4)
        val off = vm.page() as ServerPage.Off
        assertEquals(qwen, off.chosen)
        assertEquals(4, off.slots)
        vm.start()
        assertEquals(listOf(qwen to 4), server.started)
    }

    @Test fun offWithNoModelsHasNothingToStart() {
        library.value = emptyList()
        val vm = viewModel()
        val off = vm.page() as ServerPage.Off
        assertTrue(off.models.isEmpty())
        assertNull(off.chosen)
        vm.start()
        assertTrue(server.started.isEmpty())
    }

    @Test fun startingShowsProgress() {
        val vm = viewModel()
        server.state.value = ServingState.Starting(qwen)
        assertEquals(ServerPage.Starting("Qwen3.5 4B", null), vm.page())
        server.state.value = ServingState.Starting(qwen, 0.4f)
        assertEquals(ServerPage.Starting("Qwen3.5 4B", 0.4f), vm.page())
    }

    @Test fun servingShowsUrlKeyAndLog() {
        val vm = viewModel()
        serving()
        addresses.value = listOf("10.0.0.7", "192.168.1.20")
        server.log.value = answered
        val page = vm.page() as ServerPage.Serving
        assertEquals("Qwen3.5 4B", page.name)
        assertEquals(listOf("http://10.0.0.7:8080", "http://192.168.1.20:8080"), page.urls)
        assertEquals(hidden, page.key.shown)
        assertEquals(grouped, page.key.copy)
        assertEquals(2, page.slots)
        assertEquals(0, page.busy)
        // the last request's predicted tokens over its time
        assertEquals("16.5 tok/s", page.speed)
        assertEquals(
            listOf(
                Triple(
                    "POST /v1/messages",
                    "12:04:51\u00A0· 192.168.1.12\u00A0· 1,912\u00A0in / 233\u00A0out\u00A0· 14.1 s",
                    "200",
                ),
                Triple("/v1/models", "12:04:50\u00A0· 192.168.1.12\u00A0· turned away", "401"),
            ),
            page.log.map { Triple(it.title, it.line.english, it.status) },
        )
        assertEquals("Light", page.heat?.english)
        assertTrue(page.charging)
        assertEquals(ConnectTool.entries, page.snippets.map { it.tool })
    }

    @Test fun servingWithNoRequestYetHasNoSpeed() {
        val vm = viewModel()
        serving()
        server.log.value =
            RequestLog(listOf(LogLine(noon, "192.168.1.12", null, "/v1/models", 401, null, null, null)), asked = true)
        assertNull((vm.page() as ServerPage.Serving).speed)
    }

    @Test fun servingWithNoWifiAddressHasNoUrlOrSnippets() {
        val vm = viewModel()
        serving()
        addresses.value = emptyList()
        val page = vm.page() as ServerPage.Serving
        assertTrue(page.urls.isEmpty())
        assertTrue(page.snippets.isEmpty())
    }

    @Test fun servingSaysWhenThePhoneIsNotCharging() {
        val vm = viewModel()
        serving()
        charging.value = false
        assertFalse((vm.page() as ServerPage.Serving).charging)
    }

    @Test fun theHeatIsTheSameWordOnThePageAndTheDockedView() {
        val vm = viewModel()
        serving()
        val docked = vm.docked.keepAlive(background)
        val words = listOf("None", "Light", "Moderate", "Severe", "Critical", "Emergency", "Shutdown")
        words.forEachIndexed { status, word ->
            thermal.value = Thermal(status)
            assertEquals(word, (vm.page() as ServerPage.Serving).heat?.english)
            assertEquals(word, (docked.value as Docked.Showing).heat?.english)
        }
        thermal.value = null
        assertNull((vm.page() as ServerPage.Serving).heat)
        assertNull((docked.value as Docked.Showing).heat)
    }

    /** A model with an image reader: the Server says the size Models says for it, the file and its reader together. */
    @Test fun aModelsSizeIsTheOneModelsShows() {
        val gemmaWithReader = LibraryModel(gemma, "Gemma 3 4B", 2_490_000_000, null, true, readerBytes = 850_000_000)
        library.value = listOf(gemmaWithReader)
        val shown =
            ModelEntry
                .of(gemmaWithReader)
                .size!!
                .text()
                .english
        assertEquals("3.3\u00A0GB", shown)
        val detail = (viewModel().page() as ServerPage.Off).models.single().detail
        assertEquals("Q4_K_M\u00A0· $shown", detail.english)
    }

    @Test fun aModelUnderAGigabyteIsSizedInMegabytes() {
        library.value = listOf(LibraryModel(qwen, "Small", 532_000_000, null, true, readerBytes = 207_000_000))
        val detail = (viewModel().page() as ServerPage.Off).models.single().detail
        assertEquals("Q4_K_M\u00A0· 739\u00A0MB", detail.english)
    }

    @Test fun keyIsMaskedUntilRevealed() {
        val vm = viewModel()
        serving()
        val masked = vm.page() as ServerPage.Serving
        assertFalse(masked.key.revealed)
        assertEquals(hidden, masked.key.shown)
        masked.snippets.forEach { snippet ->
            assertFalse(snippet.shown, grouped in snippet.shown)
            // copying a snippet copies the key itself
            assertTrue(snippet.copy, grouped in snippet.copy)
        }

        vm.reveal(true)
        val revealed = vm.page() as ServerPage.Serving
        assertTrue(revealed.key.revealed)
        assertEquals(grouped, revealed.key.shown)
        revealed.snippets.forEach { assertTrue(it.shown, grouped in it.shown) }

        vm.reveal(false)
        assertEquals(hidden, (vm.page() as ServerPage.Serving).key.shown)
    }

    /** The key is the person's own: typed before serving, kept when serving starts (D249). */
    @Test fun theKeyTypedIsKeptWhenServingStarts() {
        server.key.value = null
        val vm = viewModel()
        vm.choose(qwen)
        val empty = vm.page() as ServerPage.Off
        assertEquals("", empty.key)
        assertFalse("no key, no start", empty.canStart)
        vm.typeKey("  my own key ")
        assertTrue((vm.page() as ServerPage.Off).canStart)
        vm.start()
        assertEquals("my own key", server.key.value)
        assertEquals(listOf(qwen to 1), server.started)
    }

    @Test fun aKeyThatCantBeSavedStartsNothingAndSaysSoUnderItsField() {
        val vm = viewModel()
        vm.choose(qwen)
        assertEquals("the key kept shows in the field", "K7QM4RTX9HCD2WNB", (vm.page() as ServerPage.Off).key)
        server.keyFails = true
        vm.typeKey("another")
        vm.start()
        val off = vm.page() as ServerPage.Off
        assertTrue(off.keyNotSaved)
        assertEquals("the field keeps it", "another", off.key)
        assertTrue(server.started.isEmpty())
        vm.typeKey("another!")
        assertFalse("typing again clears it", (vm.page() as ServerPage.Off).keyNotSaved)
    }

    @Test fun stopGoesToServerMode() {
        val vm = viewModel()
        serving()
        vm.stop()
        assertEquals(1, server.stops)
    }

    @Test fun failedOffersRetry() {
        val vm = viewModel()
        vm.choose(qwen)
        vm.setSlots(2)
        server.state.value = ServingState.Failed(ServingFailure.NoPort)
        assertEquals(ServerPage.Failed(ServingFailure.NoPort), vm.page())
        vm.retry()
        assertEquals(listOf(qwen to 2), server.started)
    }

    @Test fun theOffPageComesBackAfterAStop() {
        val vm = viewModel()
        serving()
        assertTrue(vm.page() is ServerPage.Serving)
        server.state.value = ServingState.Off
        assertTrue(vm.page() is ServerPage.Off)
    }

    @Test fun busyFollowsTheRequestsUnderWay() {
        val vm = viewModel()
        serving()
        server.log.update { it.copy(busy = 1) }
        val page = vm.page() as ServerPage.Serving
        assertEquals(1, page.busy)
        assertEquals("1 of 2 busy", ServerFormat.busy(page.busy, page.slots).english)
    }

    @Test fun revealResetsWhenServingStops() {
        val vm = viewModel()
        serving()
        vm.reveal(true)
        assertTrue((vm.page() as ServerPage.Serving).key.revealed)
        server.state.value = ServingState.Off
        serving()
        val next = vm.page() as ServerPage.Serving
        assertFalse("the next session opens with the key masked", next.key.revealed)
        // and a restart (Starting again) masks it too
        vm.reveal(true)
        server.state.value = ServingState.Starting(qwen)
        serving()
        assertFalse((vm.page() as ServerPage.Serving).key.revealed)
    }

    @Test fun keyShowsInFourGroups() {
        val vm = viewModel()
        serving()
        vm.reveal(true)
        val shown = vm.page() as ServerPage.Serving
        // stored without dashes; shown, copied and put in the snippets in four groups, which Typable matching takes
        assertEquals(grouped, shown.key.shown)
        assertEquals(grouped, shown.key.copy)
        shown.snippets.forEach { assertTrue(it.copy, grouped in it.copy) }
        assertTrue(shown.snippets.none { "K7QM4RTX9HCD2WNB" in it.copy })
    }

    @Test fun dockedShowsTokensPerSecondHeatSlotsAndLastRequest() {
        val vm = viewModel()
        serving()
        server.log.value = answered.copy(busy = 1)
        val docked = vm.docked.keepAlive(background).value as Docked.Showing
        assertEquals("16.5", docked.speed)
        assertEquals("1 of 2", docked.busy.english)
        assertEquals("Light", docked.heat?.english)
        assertEquals("POST /v1/messages\u00A0· 200\u00A0· 12:04:51", docked.last)
        assertEquals("http://192.168.1.20:8080", docked.url)
    }

    @Test fun dockedBeforeAnyRequestHasNoSpeedAndNoLastRequest() {
        val vm = viewModel()
        serving()
        thermal.value = null
        addresses.value = emptyList()
        val docked = vm.docked.keepAlive(background).value as Docked.Showing
        assertNull(docked.speed)
        assertEquals("0 of 2", docked.busy.english)
        assertNull(docked.heat)
        assertNull(docked.last)
        assertNull(docked.url)
    }

    @Test fun servingEndedLeavesDockedInTheViewModel() {
        val vm = viewModel()
        serving()
        val docked = vm.docked.keepAlive(background)
        assertTrue(docked.value is Docked.Showing)
        server.state.value = ServingState.Off
        assertEquals(Docked.Ended, docked.value)
    }
}
