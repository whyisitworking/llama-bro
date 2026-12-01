package com.suhel.llamabro.demo.models

import com.suhel.llamabro.demo.data.ModelSenses
import com.suhel.llamabro.demo.eventually
import com.suhel.llamabro.demo.letAWrongActionLand
import com.suhel.llamabro.demo.models.TestHub.Refusal
import com.suhel.llamabro.hub.HfModel
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.atomic.AtomicInteger

class ModelRepositoryTest : ModelRepositoryFixture() {
    @Test fun aModelWhoseHeaderHasNoChatTemplateIsNoChatModel() =
        runBlocking {
            testHub.install(swift, other)
            val repo = repository()
            eventually("both listed, both chat models by their names") {
                repo.library.first().let { all -> all.size == 2 && all.all { it.chats } }
            }
            // the header read before a load (D155) found no chat template: an embedding or rerank model
            settings.setSenses(
                other.toString(),
                ModelSenses(thinks = false, sees = false, hears = false, chats = false),
            )
            eventually("the header's word is the library's") {
                repo.library
                    .first()
                    .single { it.key == other }
                    .chats == false
            }
            assertTrue(
                repo.library
                    .first()
                    .single { it.key == swift }
                    .chats,
            )
        }

    @Test fun getEnqueuesOnce() {
        val repo = repository()
        repo.get(swift)
        repo.settle()
        assertEquals(listOf(swift), scheduler.enqueued)
    }

    @Test fun getOfACachedModelDoesNotEnqueue() {
        testHub.install(swift)
        val repo = repository()
        repo.get(swift)
        repo.settle() // the Get's step, which asks the hub, has run
        assertTrue(scheduler.enqueued.isEmpty())
    }

    @Test fun pauseKeepsThePartialAndGetResumes() =
        runBlocking {
            val repo = repository()
            testHub.partial(swift)
            repo.pause(swift)
            assertEquals(listOf(swift), scheduler.cancelled)
            val paused = repo.stateBecomes(swift) { it is DownloadStatus.Partial } as DownloadStatus.Partial
            assertTrue("pause must not delete what arrived", paused.bytesDone > 0)
            repo.get(swift)
            scheduler.awaitEnqueued(swift)
        }

    @Test fun cancelDeletesThePartial() =
        runBlocking {
            val repo = repository()
            testHub.partial(swift)
            repo.cancel(swift)
            assertEquals(listOf(swift), scheduler.cancelled)
            repo.stateBecomes(swift) { it == DownloadStatus.Absent }
            assertFalse(testHub.onPhone(swift))
        }

    @Test fun insufficientStorageIsReported() =
        runBlocking {
            val repo = repository()
            testHub.refuse(swift, Refusal.InsufficientStorage)
            val state = repo.stateBecomes(swift) { it is DownloadStatus.Failed } as DownloadStatus.Failed
            assertEquals(DownloadFailure.Kind.InsufficientStorage, state.failure.kind)
            assertTrue("the bytes needed are said", (state.failure.neededBytes ?: 0) > 0)
        }

    @Test fun aDownloadThatCompletesIsListedWithoutBeingTold() =
        runBlocking<Unit> {
            val repo = repository()
            testHub.publish(swift)
            repo.get(swift)
            repo.downloadingIs(listOf(swift))
            // the worker, here the test, downloads through the same hub and tells the repository nothing
            hub.download(swift).collect()
            withTimeout(5_000) { repo.library.first { rows -> rows.any { it.key == swift } } }
            repo.downloadingIs(emptyList())
        }

    @Test fun libraryShowsTheModelsOwnNameForEveryFileOfACatalogRepo() =
        runBlocking {
            testHub.install(swift, swiftQ8, other)
            val rows = repository().library.first().associateBy { it.key }
            // one name per model on every surface (D50): the catalog's for any file of its repo, else the shown repo
            // name
            assertEquals("Qwen3.5 0.8B", rows.getValue(swift).name)
            assertEquals("Qwen3.5 0.8B", rows.getValue(swiftQ8).name)
            assertEquals("Some Model", rows.getValue(other).name)
            assertTrue("the size is the hub's", rows.getValue(swift).sizeBytes > 0)
        }

    @Test fun libraryMarksTheDefault() =
        runBlocking {
            testHub.install(swift, other)
            settings.pinDefault(other.toString())
            val rows = repository().library.first().associateBy { it.key }
            assertTrue(rows.getValue(other).isDefault)
            assertFalse(rows.getValue(swift).isDefault)
        }

    @Test fun libraryUpdatesAfterAModelIsRemoved() =
        runBlocking {
            testHub.install(swift)
            val repo = repository()
            assertEquals(1, repo.library.first().size)
            repo.remove(swift)
            assertEquals(0, repo.library.first().size)
        }

    @Test fun downloadingListsAStartedModelUntilItIsOnThePhone() =
        runBlocking<Unit> {
            val repo = repository()
            assertEquals(emptyList<HfModel>(), repo.downloading.first())
            repo.get(swift)
            repo.downloadingIs(listOf(swift))
            testHub.install(swift)
            repo.changed()
            repo.downloadingIs(emptyList())
        }

    @Test fun savingATokenRestartsOnlyTheDownloadsRefusedForWantOfOne() =
        runBlocking<Unit> {
            val other = HfModel.parse("unsloth/Qwen3.5-4B-GGUF:Q4_K_M")
            val repo = repository()
            repo.get(swift)
            scheduler.awaitEnqueued(swift)
            repo.get(other)
            // both are written down before the token arrives
            repo.downloadingIs(listOf(swift, other).sortedBy { it.toString() })
            // the 0.8B is refused for want of a token, so the 4B waiting behind it starts, and fails on the network,
            // which the worker would retry: it keeps its place
            testHub.refuse(swift, Refusal.Unauthorized)
            scheduler.endWork(swift) // the worker fails for good
            scheduler.awaitEnqueued(swift, other)
            testHub.refuse(other, Refusal.Network)
            repo.stateBecomes(other) { it is DownloadStatus.Failed }
            scheduler.enqueued.clear()
            assertTrue(swift.toString() in settings.settings.first().downloadsNeedingToken)

            repo.tokenSaved()
            // the 0.8B's Get clears its need for a token as its step runs; the settle waits out the rest of that step
            eventually("the 0.8B is asked again") {
                swift.toString() !in settings.settings.first().downloadsNeedingToken
            }
            repo.settle()
            assertEquals("the 0.8B waits for the 4B under way", emptyList<HfModel>(), scheduler.enqueued)
            testHub.install(other)
            scheduler.awaitEnqueued(swift) // the network failure is not the token's business: only the 0.8B starts
        }

    @Test fun aSecondDownloadWaitsForTheFirst() =
        runBlocking<Unit> {
            val repo = repository()
            repo.get(swift)
            scheduler.awaitEnqueued(swift)
            repo.get(other)
            repo.downloadingIs(listOf(other, swift).sortedBy { it.toString() })
            repo.settle()
            assertEquals("one download at a time (D44)", listOf(swift), scheduler.enqueued)
            testHub.install(swift) // the worker completes the first
            scheduler.awaitEnqueued(swift, other)
        }

    @Test fun aRestartCarriesOnTheQueue() =
        runBlocking<Unit> {
            // the last process left three pending: the 0.8B's work still running in WorkManager, Some-Model waiting
            // with no work, and the 4B paused by the person
            for (key in listOf(swift, other, third)) settings.addPendingDownload(key.toString())
            settings.setDownloadPaused(third.toString(), true)
            scheduler.scheduled(swift)
            val repo = repository()
            repo.settle() // the restore has run
            assertEquals("the running one carries on; nothing else starts", emptyList<HfModel>(), scheduler.enqueued)
            scheduler.endWork(swift)
            scheduler.awaitEnqueued(other) // the waiting one starts by itself; the paused one stays paused
            repo.settle()
            assertEquals(listOf(other), scheduler.enqueued)
        }

    @Test fun aRestoredDownloadWhoseWorkEndsBeforeItIsWatchedStillMovesTheQueueOn() =
        runBlocking<Unit> {
            for (key in listOf(swift, other)) settings.addPendingDownload(key.toString())
            scheduler.scheduled(swift)
            // the 0.8B's work is seen running at the restart, and ends before the repository starts watching it
            scheduler.afterIsScheduled = { if (it == swift) scheduler.endWork(swift) }
            repository()
            scheduler.awaitEnqueued(other)
        }

    @Test fun aRestartWithNothingRunningStartsTheFirstWaiting() =
        runBlocking<Unit> {
            settings.addPendingDownload(other.toString())
            repository()
            scheduler.awaitEnqueued(other)
        }

    @Test fun workThatEndsOutsideTheHubMovesTheQueueOn() =
        runBlocking<Unit> {
            val repo = repository()
            repo.get(swift)
            scheduler.awaitEnqueued(swift)
            repo.get(other)
            repo.downloadingIs(listOf(other, swift).sortedBy { it.toString() })
            // the notification's Cancel, or the worker giving up after its stalled tries: the hub's state doesn't end
            scheduler.endWork(swift)
            scheduler.awaitEnqueued(swift, other)
        }

    @Test fun aCompletionBeforeTheWatchStartsIsNotLost() =
        runBlocking<Unit> {
            testHub.publish(swift)
            // the download completes as it is handed over, before the repository watches the hub's state
            scheduler.onEnqueue = { if (it == swift) testHub.install(swift) }
            val repo = repository()
            repo.get(other)
            scheduler.awaitEnqueued(other)
            repo.get(swift)
            scheduler.endWork(other) // Some-Model's work ends, the 0.8B starts and completes at once
            scheduler.awaitEnqueued(other, swift)
            testHub.publish(third)
            repo.get(third)
            scheduler.awaitEnqueued(other, swift, third)
        }

    @Test fun aDownloadStoppedOutsideTheAppIsNotStartedAgainAtTheNextLaunch() =
        runBlocking<Unit> {
            val repo = repository()
            repo.get(swift)
            scheduler.awaitEnqueued(swift)
            // the notification's Cancel, or the worker giving up: the person saw it stop
            scheduler.endWork(swift)
            assertEquals(DownloadStatus.Partial(0, 0), repo.stateBecomes(swift) { it is DownloadStatus.Partial })
            // the next launch: a new repository over the same settings and WorkManager
            scheduler.enqueued.clear()
            val next = repository()
            next.settle() // the restore has run
            assertEquals("nothing starts unasked (D64)", emptyList<HfModel>(), scheduler.enqueued)
            assertEquals(listOf(swift), next.downloading.first())
            next.get(swift) // Resume starts it
            scheduler.awaitEnqueued(swift)
        }

    @Test fun aLateEndOfAPausedRunDoesNotEndTheRunAResumeStarted() =
        runBlocking<Unit> {
            // a cancel takes a moment to be recorded; Resume is tapped meanwhile, and the paused run's end arrives
            // after the resumed run has started
            val recorded = CompletableDeferred<Unit>()
            scheduler.cancelGate = recorded
            val repo = repository()
            repo.get(swift)
            scheduler.awaitEnqueued(swift)
            repo.pause(swift)
            repo.get(swift)
            recorded.complete(Unit)
            scheduler.awaitEnqueued(swift, swift)
            repo.get(other)
            repo.settle()
            assertEquals("the resumed run still runs, so Some-Model waits", listOf(swift, swift), scheduler.enqueued)
            assertEquals(listOf(swift), scheduler.running)
        }

    @Test fun pauseThenResumeLeavesOneDownloadRunning() =
        runBlocking<Unit> {
            val repo = repository()
            repo.get(swift)
            scheduler.awaitEnqueued(swift)
            repo.get(other)
            repo.downloadingIs(listOf(other, swift).sortedBy { it.toString() })
            repo.pause(swift)
            repo.get(swift) // Resume, tapped at once
            scheduler.awaitEnqueued(swift, other)
            repo.settle()
            assertEquals("one download at a time", listOf(other), scheduler.running)
        }

    @Test fun pausingADownloadThatHadNotStartedReadsPaused() =
        runBlocking<Unit> {
            val repo = repository()
            repo.get(swift)
            scheduler.awaitEnqueued(swift)
            repo.get(other)
            repo.downloadingIs(listOf(other, swift).sortedBy { it.toString() })
            repo.pause(other)
            assertEquals(DownloadStatus.Partial(0, 0), repo.stateBecomes(other) { it is DownloadStatus.Partial })
        }

    @Test fun pausingTheDownloadUnderWayStartsTheNext() =
        runBlocking<Unit> {
            val repo = repository()
            repo.get(swift)
            scheduler.awaitEnqueued(swift)
            repo.get(other)
            repo.settle()
            assertEquals("Some-Model waits for the 0.8B", listOf(swift), scheduler.enqueued)
            repo.pause(swift)
            scheduler.awaitEnqueued(swift, other)
            assertEquals(listOf(bystander, swift), scheduler.cancelled)
        }

    @Test fun aModelAlreadyOnThePhoneIsNotListedAsDownloading() =
        runBlocking<Unit> {
            testHub.install(swift)
            val repo = repository()
            repo.get(swift)
            assertEquals(emptyList<HfModel>(), repo.downloading.first())
        }

    @Test fun cancelAndRemoveDropTheDownload() =
        runBlocking<Unit> {
            val repo = repository()
            repo.get(swift)
            repo.get(other)
            repo.downloadingIs(listOf(other, swift).sortedBy { it.toString() })
            repo.cancel(swift)
            repo.downloadingIs(listOf(other))
            repo.remove(other)
            repo.downloadingIs(emptyList())
        }

    @Test fun pauseKeepsTheDownloadListed() =
        runBlocking<Unit> {
            val repo = repository()
            repo.get(swift)
            repo.downloadingIs(listOf(swift))
            repo.pause(swift)
            assertEquals(listOf(swift), repo.downloading.first())
        }

    @Test fun libraryNamesWhenEachModelWasLastUsedAndPutsTheLatestFirst() =
        runBlocking {
            testHub.install(swift, swiftQ8, other)
            val used = MutableStateFlow(mapOf(other.toString() to 5L, swift.toString() to 9L))
            val repo = repository(lastUsed = used)
            val rows = repo.library.first()
            assertEquals(listOf(swift, other, swiftQ8), rows.map { it.key })
            assertEquals(listOf(9L, 5L, null), rows.map { it.lastUsed })
            used.value = used.value + (swiftQ8.toString() to 12L) // a reply from the Q8 file
            assertEquals(
                swiftQ8,
                repo.library
                    .first { it.first().lastUsed == 12L }
                    .first()
                    .key,
            )
        }

    @Test fun aReaderAfterAChangeSeesTheNewScan() =
        runBlocking {
            testHub.install(swift)
            val repo = repository()
            val readers = List(3) { async { repo.library.first() } }
            readers.forEach { assertEquals(listOf(swift), it.await().map { row -> row.key }) }
            testHub.install(other)
            repo.changed()
            // a reader after a change waits for the new scan, never the old one
            assertEquals(
                setOf(swift, other),
                repo.library
                    .first()
                    .map { it.key }
                    .toSet(),
            )
        }

    @Test fun theCacheIsScannedOncePerChangeWhoeverCollects() =
        runBlocking {
            testHub.install(swift)
            val scans = AtomicInteger()
            val repo = repository(installed = { hub.installed().also { scans.incrementAndGet() } })
            val readers = List(3) { async { repo.library.first() } }
            readers.forEach { assertEquals(listOf(swift), it.await().map { row -> row.key }) }
            assertEquals(1, scans.get())
            testHub.install(other)
            repo.changed()
            assertEquals(
                setOf(swift, other),
                repo.library
                    .first()
                    .map { it.key }
                    .toSet(),
            )
            // one new scan for the library, plus `changed`'s own look at which downloads finished
            eventually("the scans") { scans.get() >= 3 }
            // no event marks the last scan, so a stray fourth one is given a moment to show
            letAWrongActionLand()
            assertEquals(3, scans.get())
        }

    @Test fun aTokenSavedAfterARestartStartsTheDownloadRefusedForWantOfOne() =
        runBlocking<Unit> {
            val repo = repository()
            repo.get(swift)
            scheduler.awaitEnqueued(swift)
            testHub.refuse(swift, Refusal.Unauthorized)
            repo.stateBecomes(swift) { it is DownloadStatus.Failed }
            scheduler.endWork(swift) // the worker fails for good
            withTimeout(5_000) { settings.settings.first { swift.toString() in it.downloadsNeedingToken } }
            // the next launch: a new hub no longer knows why it stopped, and the row reads paused
            val restarted = TestHub()
            scheduler.enqueued.clear()
            val next =
                ModelRepository(
                    restarted.hub,
                    settings,
                    scheduler,
                    CoroutineScope(SupervisorJob() + Dispatchers.Unconfined).also(scopes::add),
                )
            next.settle()
            assertEquals("nothing starts unasked (D64)", emptyList<HfModel>(), scheduler.enqueued)
            next.tokenSaved()
            scheduler.awaitEnqueued(swift)
            restarted.close()
        }
}
