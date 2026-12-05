package com.suhel.llamabro.demo.ui.models

import com.suhel.llamabro.DeviceKind
import com.suhel.llamabro.demo.designsystem.patterns.models.DownloadStage
import com.suhel.llamabro.demo.models.Catalog
import com.suhel.llamabro.demo.models.DeviceFacts
import com.suhel.llamabro.demo.models.DownloadFailure
import com.suhel.llamabro.demo.models.DownloadStatus
import com.suhel.llamabro.demo.models.RepoFile
import com.suhel.llamabro.demo.text.asUiText
import com.suhel.llamabro.demo.text.english
import com.suhel.llamabro.demo.ui.shutDown
import com.suhel.llamabro.hub.HfModel
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import kotlin.coroutines.EmptyCoroutineContext

/** A card's ✕ (docs/design/models-page.md §4.5): when it asks first, what its answer cancels, and what failed. */
@OptIn(ExperimentalCoroutinesApi::class)
class ModelSheetCancelTest {
    private val models = FakeModelLibrary()
    private val viewModels = mutableListOf<ModelSheetViewModel>()
    private val q8 = RepoFile("Qwen3.5-4B-Q8_0.gguf", "Q8_0", 4_500_000_000)
    private val deep = ModelEntry.of(Catalog.picks.last())
    private val deepQ4 = HfModel.parse("unsloth/Qwen3.5-4B-GGUF:Q4_K_M")

    /** The model with its image reader. */
    private val whole = 2_740_937_888L + 675_569_344L

    private val main = UnconfinedTestDispatcher()

    @Before fun setUpMain() = Dispatchers.setMain(main)

    @After fun stop() = shutDown(main, viewModels)

    private fun viewModel(): ModelSheetViewModel =
        ModelSheetViewModel(
            deep,
            FakeHubCard(),
            models,
            { DeviceFacts(budgetBytes = 8L shl 30, chip = DeviceKind.Npu) },
            {},
            null,
            EmptyCoroutineContext,
            background = CoroutineScope(main),
        ).also { viewModels += it }

    /** The card as drawn: present once every local read has answered. */
    private val ModelSheetViewModel.now: CardView get() = checkNotNull(view.value) { "the card isn't drawn yet" }

    @Test fun cancelPastThreeHundredMegabytesAsksFirst() =
        runTest {
            models.queue.value = listOf(deepQ4)
            models.status(deepQ4).value = DownloadStatus.Downloading(310_000_000, whole, null, null)
            val vm = viewModel()
            val line = "Qwen3.5 4B: 0.3 of 3.4\u00A0GB has arrived. Cancelling deletes it."
            val question = CancelQuestion(deepQ4, line.asUiText(), stopped = false)
            vm.cancel()
            assertEquals("it asks first", question, vm.asking.value?.inEnglish)
            assertTrue(models.cancelled.isEmpty())
            vm.keepDownload()
            assertNull(vm.asking.value)
            assertTrue(models.cancelled.isEmpty())
            vm.cancel()
            vm.confirmCancel()
            assertEquals(listOf(deepQ4), models.cancelled)
            assertNull(vm.asking.value)
        }

    /** Final review, Minor 6: confirming cancels the download the dialog named, never one that started since. */
    @Test fun confirmingCancelsOnlyTheDownloadTheQuestionNamed() =
        runTest {
            val deepQ8 = HfModel.parse("unsloth/Qwen3.5-4B-GGUF:Q8_0")
            models.queue.value = listOf(deepQ4)
            models.status(deepQ4).value = DownloadStatus.Downloading(310_000_000, whole, null, null)
            val vm = viewModel()
            vm.cancel()
            assertNotNull("it asks first", vm.asking.value)
            // while it is asked, Q4_K_M lands and Q8_0 of the same repo starts
            models.status(deepQ4).value = DownloadStatus.Complete
            models.queue.value = listOf(deepQ8)
            models.status(deepQ8).value = DownloadStatus.Downloading(400_000_000, q8.bytes, null, null)
            assertEquals("Q8_0", (vm.now.foot as CardFoot.Download).view.quant)
            assertNull("the question went with its download", vm.asking.value)
            vm.confirmCancel()
            assertTrue(models.cancelled.isEmpty())
            assertNull(vm.asking.value)
        }

    @Test fun aStoppedDownloadAsksToBeRemovedHoweverLittleHasArrived() =
        runTest {
            models.queue.value = listOf(deepQ4)
            models.status(deepQ4).value = stopped(1_000_000)
            val vm = viewModel()
            vm.cancel()
            assertEquals(
                "Remove this download?",
                vm.asking.value
                    ?.title
                    ?.english,
            )
            assertTrue(models.cancelled.isEmpty())
            vm.confirmCancel()
            assertEquals(listOf(deepQ4), models.cancelled)
        }

    /** The same download, and the same question, as on Downloads and in a row. */
    @Test fun aDownloadTheWorkerTriesAgainIsNotAStoppedOne() =
        runTest {
            models.queue.value = listOf(deepQ4)
            models.status(deepQ4).value = stopped(1_000_000)
            models.running.value = deepQ4
            val vm = viewModel()
            assertEquals(DownloadStage.Downloading, (vm.now.foot as CardFoot.Download).view.stage)
            vm.toggle()
            assertEquals(listOf(deepQ4), models.paused)
            vm.cancel()
            assertNull("it cancels without asking", vm.asking.value)
        }

    private fun stopped(done: Long) =
        DownloadStatus.Failed(DownloadFailure(DownloadFailure.Kind.Network, retryable = true), done, whole)

    @Test fun cancelUnderThreeHundredMegabytesDoesntAsk() =
        runTest {
            models.queue.value = listOf(deepQ4)
            models.status(deepQ4).value = DownloadStatus.Partial(200_000_000, whole)
            val vm = viewModel()
            vm.cancel()
            assertNull("it cancels without asking", vm.asking.value)
            assertEquals(listOf(deepQ4), models.cancelled)
        }

    @Test fun aCancelThatCantStopTheWorkSaysSo() =
        runTest {
            models.cancels = false
            models.queue.value = listOf(deepQ4)
            models.status(deepQ4).value = DownloadStatus.Partial(0, whole)
            val vm = viewModel()
            vm.cancel()
            assertEquals(
                Problem("Couldn't cancel the download of Qwen3.5 4B.".asUiText(), "Try again.".asUiText()),
                vm.problem.value?.inEnglish,
            )
            vm.dismissProblem()
            assertNull(vm.problem.value)
        }
}
