package com.suhel.llamabro.demo.ui.models

import com.suhel.llamabro.demo.designsystem.patterns.models.DownloadStage
import com.suhel.llamabro.demo.models.Catalog
import com.suhel.llamabro.demo.models.DownloadFailure
import com.suhel.llamabro.demo.models.DownloadRecord
import com.suhel.llamabro.demo.models.DownloadStatus
import com.suhel.llamabro.demo.models.LibraryModel
import com.suhel.llamabro.demo.text.english
import com.suhel.llamabro.hub.HfModel
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.IOException
import java.util.concurrent.Executors

/** The Downloads page, and the glance of it the sidebar and the Models bar show. */
@OptIn(ExperimentalCoroutinesApi::class)
class DownloadsViewModelTest {
    private val main = UnconfinedTestDispatcher()
    private val library = FakeModelLibrary()
    private val arrived = MutableStateFlow<Set<String>>(emptySet())
    private val online = MutableStateFlow(true)
    private val swift = Catalog.suggested[0].key
    private val writer = Catalog.suggested[1].key
    private val deep = Catalog.suggested[2].key

    @Before fun setUp() = Dispatchers.setMain(main)

    @After fun tearDown() = Dispatchers.resetMain()

    private fun viewModel() =
        DownloadsViewModel(library, arrived, { seen -> arrived.update { it - seen } }, online, main) { FREE }

    private fun queue(vararg downloads: Pair<HfModel, DownloadStatus>) {
        library.recorded.value = downloads.associate { (key, _) -> key to DownloadRecord(key, "$key", null, GB) }
        downloads.forEach { (key, status) -> library.status(key).value = status }
        library.queue.value = downloads.map { it.first }
    }

    private fun onPhone(key: HfModel) {
        library.shelf.update { it.orEmpty() + LibraryModel(key, "$key", GB, null, isDefault = false) }
    }

    private fun running(done: Long) = DownloadStatus.Downloading(done, GB, null, null)

    private val dropped = DownloadStatus.Failed(DownloadFailure(DownloadFailure.Kind.Network, true), GB / 2, GB)

    private suspend fun DownloadsViewModel.shown(): DownloadsPage = page.first { it != null }!!

    private fun TestScope.open(vm: DownloadsViewModel) = backgroundScope.launch(main) { vm.page.collect {} }

    @Test fun eachDownloadIsInItsGroup() =
        runTest(main) {
            queue(swift to running(GB / 4), writer to DownloadStatus.Partial(GB / 2, GB), deep to dropped)
            library.running.value = swift
            val page = viewModel().shown()
            assertEquals(listOf(swift, writer), page.arriving.map { it.entry.key })
            assertEquals("a paused one is still arriving", DownloadStage.Paused, page.arriving[1].view.stage)
            assertEquals(listOf(deep), page.needsYou.map { it.entry.key })
            assertFalse(page.isEmpty)
        }

    @Test fun theFreeSpaceIsReadOffTheMainThread() =
        runTest(main) {
            val disk = Executors.newSingleThreadExecutor { Thread(it, "disk") }.asCoroutineDispatcher()
            disk.use {
                val readOn = CompletableDeferred<String>()
                val vm =
                    DownloadsViewModel(library, arrived, {}, online, disk) {
                        readOn.complete(Thread.currentThread().name)
                        FREE
                    }
                open(vm)
                // the name has the coroutine's after it while assertions are on
                assertEquals("disk", readOn.await().substringBefore(" @"))
            }
        }

    @Test fun withoutANetworkWhatWouldMoveWaitsForOneAndAPausedOneStaysPaused() =
        runTest(main) {
            queue(swift to running(GB / 4), writer to DownloadStatus.Partial(GB / 2, GB))
            online.value = false
            val page = viewModel().shown()
            assertEquals(
                "Waiting for a connection",
                page.arriving[0]
                    .view.detail.english,
            )
            assertFalse(
                "Waiting for a connection" ==
                    page.arriving[1]
                        .view.detail.english,
            )
        }

    @Test fun anArrivedModelStaysWhileThePageIsOpenAndIsGoneTheNextTime() =
        runTest(main) {
            onPhone(swift)
            arrived.value = setOf(swift.toString())
            val vm = viewModel()
            val screen = open(vm)
            assertEquals(listOf(swift), vm.shown().arrived.map { it.key })
            assertEquals("it is seen", emptySet<String>(), arrived.value)
            onPhone(writer)
            arrived.value = setOf(writer.toString())
            assertEquals(
                "another lands",
                setOf(swift, writer),
                vm
                    .shown()
                    .arrived
                    .map { it.key }
                    .toSet(),
            )
            screen.cancel()
            assertEquals("the next time", emptyList<ArrivedModel>(), viewModel().shown().arrived)
        }

    @Test fun anArrivedModelThatCantChatOffersNoChat() =
        runTest(main) {
            val embedder = HfModel.parse("nomic-ai/nomic-embed-text-v1.5-GGUF:Q8_0")
            onPhone(swift)
            onPhone(embedder)
            arrived.value = setOf(swift.toString(), embedder.toString())
            val vm = viewModel()
            open(vm)
            assertEquals(
                setOf(swift to true, embedder to false),
                vm
                    .shown()
                    .arrived
                    .map { it.key to it.chats }
                    .toSet(),
            )
        }

    @Test fun anArrivalThatCantBeMarkedSeenIsStillShown() =
        runTest(main) {
            onPhone(swift)
            arrived.value = setOf(swift.toString())
            val vm =
                DownloadsViewModel(library, arrived, { throw IOException("the settings refused it") }, online, main) {
                    FREE
                }
            open(vm)
            assertEquals(listOf(swift), vm.shown().arrived.map { it.key })
            assertEquals("still to be seen next time", setOf(swift.toString()), arrived.value)
        }

    @Test fun aModelThatLandsWhileThePageIsNotOnScreenIsNotSeen() =
        runTest(main) {
            val vm = viewModel()
            open(vm).cancel()
            onPhone(swift)
            arrived.value = setOf(swift.toString())
            assertEquals(setOf(swift.toString()), arrived.value)
        }

    @Test fun aRemovedModelIsNotSaidToHaveArrived() =
        runTest(main) {
            arrived.value = setOf(swift.toString())
            assertTrue(viewModel().shown().arrived.isEmpty())
        }

    @Test fun removingAStoppedDownloadCancelsThatOneAndSaysWhenItCouldnt() =
        runTest(main) {
            queue(swift to running(GB / 4), deep to dropped)
            val vm = viewModel()
            open(vm)
            library.cancels = false
            vm.cancel(vm.shown().needsYou.single())
            assertEquals("it asks, however little has arrived", emptyList<HfModel>(), library.cancelled)
            assertEquals(
                "Remove this download?",
                vm.downloads.question.value
                    ?.title
                    ?.english,
            )
            vm.downloads.confirm()
            assertEquals(listOf(deep), library.cancelled)
            assertTrue(
                vm.problem.value!!
                    .lead.english
                    .startsWith("Couldn't cancel"),
            )
        }

    @Test fun aRowWhoseDownloadEndedNeverCancelsAnotherSizeOfItsModel() =
        runTest(main) {
            val q4 = HfModel.parse("unsloth/Qwen3.5-0.8B-GGUF:Q4_K_M")
            val q8 = HfModel.parse("unsloth/Qwen3.5-0.8B-GGUF:Q8_0")
            queue(q4 to running(GB / 4), q8 to running(GB / 4))
            val vm = viewModel()
            open(vm)
            val row = vm.shown().arriving.first { it.entry.key == q4 }
            // q4 lands as its ✕ is tapped: the row still shows, and q8 of the same model goes on
            queue(q8 to running(GB / 4))
            vm.cancel(row)
            assertEquals(emptyList<HfModel>(), library.cancelled)
        }

    @Test fun theLibrarysEmbedderIsNoDownloadOfThePage() =
        runTest(main) {
            queue(Catalog.embedder.key to running(1))
            assertTrue(viewModel().shown().isEmpty)
            assertEquals(StorageInfo(0, FREE), viewModel().shown().storage)
        }

    @Test fun theGlancePutsAFailureFirstAndSaysAShareOnlyWhenEverySizeIsKnown() =
        runTest(main) {
            suspend fun note() = DownloadsGlance.of(library.downloadItems().first()).note.english
            assertEquals("Nothing arriving", note())
            queue(swift to running(GB / 4), writer to DownloadStatus.Partial(GB / 2, GB))
            assertEquals("2 arriving\u00A0· 37%", note())
            // not the catalog's, and no record: nothing says its size until the hub does
            val unknown = HfModel.parse("someone/Foo-GGUF:Q4_K_M")
            library.status(unknown).value = DownloadStatus.Downloading(5, 0, null, null)
            library.queue.update { it.take(1) + unknown }
            assertEquals("2 arriving", note())
            queue(swift to running(GB / 4), deep to dropped)
            assertEquals("Needs you", note())
        }

    @Test fun oneTheWorkerTriesAgainByItselfIsStillArrivingAndItsControlPausesIt() =
        runTest(main) {
            val partial = DownloadStatus.Partial(GB / 2, GB)
            for (fallen in listOf(dropped, partial)) {
                queue(deep to fallen)
                library.running.value = deep
                val vm = viewModel()
                open(vm)
                val item = vm.shown().arriving.single()
                assertEquals("$fallen", DownloadStage.Downloading, item.view.stage)
                assertEquals("with its bytes", GB / 2, item.done)
                online.value = false
                assertEquals(
                    "Waiting for a connection",
                    vm.page
                        .first {
                            !it!!
                                .arriving
                                .single()
                                .view.detail.english
                                .contains("GB")
                        }!!
                        .arriving
                        .single()
                        .view.detail.english,
                )
                online.value = true
                library.paused.clear()
                vm.toggle(item)
                assertEquals("its control is Pause", listOf(deep), library.paused)
                assertTrue(library.got.isEmpty())
            }
            library.running.value = null
            queue(deep to dropped)
            assertEquals("the worker gave up", 1, viewModel().shown().needsYou.size)
            queue(deep to partial)
            val paused = viewModel().shown().arriving.single()
            assertEquals("the person paused it", DownloadStage.Paused, paused.view.stage)
        }

    @Test fun oneThatCantBeTriedAgainNeedsYouEvenWhileTheWorkerHasIt() =
        runTest(main) {
            val full = DownloadFailure(DownloadFailure.Kind.InsufficientStorage, false)
            queue(deep to DownloadStatus.Failed(full, GB / 2, GB))
            library.running.value = deep
            assertEquals(1, viewModel().shown().needsYou.size)
        }

    @Test fun onlyOneThatIsDownloadingMovesTheBarsRing() =
        runTest(main) {
            queue(writer to DownloadStatus.Partial(GB / 2, GB), deep to DownloadStatus.Absent)
            assertFalse(DownloadsGlance.of(library.downloadItems().first()).moving)
            queue(swift to running(GB / 4), writer to DownloadStatus.Partial(GB / 2, GB))
            assertTrue(DownloadsGlance.of(library.downloadItems().first()).moving)
        }

    private companion object {
        const val GB = 1_000_000_000L
        const val FREE = 4 * GB
    }
}
