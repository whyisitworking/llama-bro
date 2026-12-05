package com.suhel.llamabro.demo.ui.models

import com.suhel.llamabro.demo.models.Catalog
import com.suhel.llamabro.demo.models.DownloadFailure
import com.suhel.llamabro.demo.models.DownloadStatus
import com.suhel.llamabro.demo.models.Names
import com.suhel.llamabro.demo.text.asUiText
import com.suhel.llamabro.demo.text.english
import com.suhel.llamabro.demo.text.englishOrNull
import com.suhel.llamabro.hub.HfModel
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

/** A row's ring and ✕ (docs/design/models-page.md §3): they act on the repo's download; the ✕ asks past 300\u00A0MB. */
@OptIn(ExperimentalCoroutinesApi::class)
class RowDownloadsTest {
    private val library = FakeModelLibrary()
    private val deep = Catalog.suggested[2].key
    private val suggestion = ModelEntry.of(Catalog.suggested[2])
    private val problems = mutableListOf<Problem>()

    private fun kotlinx.coroutines.test.TestScope.downloads() =
        RowDownloads(library, backgroundScope, { library.queue.value }) { problems += it }

    @Test fun theRingPausesADownloadAndResumesAPausedOrStoppedOne() =
        runTest {
            library.queue.value = listOf(deep)
            val downloads = downloads()
            library.status(deep).value = DownloadStatus.Downloading(100, 1_000, 10, 90)
            downloads.toggle(suggestion) // the suggestion's row acts on its repo's download
            assertEquals(listOf(deep), library.paused)
            library.status(deep).value = DownloadStatus.Partial(100, 1_000)
            downloads.toggle(suggestion)
            assertEquals(listOf(deep), library.got.map { it.first })
        }

    @Test fun aRowWithNoDownloadDoesNothing() =
        runTest {
            val downloads = downloads()
            downloads.toggle(suggestion)
            downloads.cancel(suggestion)
            assertEquals(emptyList<Any>(), library.paused + library.cancelled)
        }

    @Test fun theCrossCancelsAtOnceUnderThreeHundredMegabytes() =
        runTest {
            library.queue.value = listOf(deep)
            library.status(deep).value = DownloadStatus.Downloading(299_000_000, 3_400_000_000, 10, 90)
            val downloads = downloads()
            downloads.cancel(ModelEntry.downloading(deep, null))
            assertEquals(listOf(deep), library.cancelled)
            assertNull(downloads.question.value)
        }

    @Test fun theCrossAsksFirstPastThreeHundredMegabytes() =
        runTest {
            library.queue.value = listOf(deep)
            library.status(deep).value = DownloadStatus.Partial(310_000_000, 3_400_000_000)
            val downloads = downloads()
            downloads.cancel(ModelEntry.downloading(deep, null))
            assertEquals(emptyList<Any>(), library.cancelled)
            assertEquals(
                "Qwen3.5 4B: 0.3 of 3.4\u00A0GB has arrived. Cancelling deletes it.",
                downloads.question.value
                    ?.detail
                    ?.english,
            )
            downloads.keep()
            assertNull(downloads.question.value)
            downloads.cancel(ModelEntry.downloading(deep, null))
            downloads.confirm()
            assertEquals(listOf(deep), library.cancelled)
            assertNull(downloads.question.value)
        }

    /** Past 300\u00A0MB the ✕ asks whether or not a total is known; with none it says what arrived. */
    @Test fun theCrossAsksPastThreeHundredMegabytesWithNoTotalKnown() =
        runTest {
            val foo = HfModel.parse("someone/Foo-7B-GGUF:Q4_K_M")
            library.queue.value = listOf(foo)
            library.status(foo).value = DownloadStatus.Partial(420_000_000, 0)
            val downloads = downloads()
            downloads.cancel(ModelEntry.downloading(foo, null))
            assertEquals(emptyList<Any>(), library.cancelled)
            assertEquals(
                "${Names.of(foo)}: 420\u00A0MB has arrived. Cancelling deletes it.",
                downloads.question.value
                    ?.detail.englishOrNull,
            )
        }

    @Test fun aStoppedDownloadsCrossAsksToRemoveItHoweverLittleHasArrived() =
        runTest {
            library.queue.value = listOf(deep)
            library.status(deep).value = stopped
            val downloads = downloads()
            downloads.cancel(ModelEntry.downloading(deep, null))
            assertEquals(emptyList<Any>(), library.cancelled)
            val asked = checkNotNull(downloads.question.value)
            assertEquals("Remove this download?" to "Remove", asked.title.english to asked.confirmLabel.english)
            assertEquals("Qwen3.5 4B: the part that has arrived will be deleted.", asked.detail.english)
            downloads.keep()
            library.status(deep).value = stopped.copy(bytesDone = 0)
            downloads.cancel(ModelEntry.downloading(deep, null))
            assertEquals(
                "Qwen3.5 4B: nothing has arrived yet.",
                downloads.question.value
                    ?.detail.englishOrNull,
            )
            downloads.confirm()
            assertEquals(listOf(deep), library.cancelled)
        }

    /** It is asked in a row, so one left over would be asked again of the next download of the file. */
    @Test fun aQuestionGoesWhenItsDownloadEndsAndDoesNotComeBack() =
        runTest {
            library.queue.value = listOf(deep)
            for (ended in listOf(DownloadStatus.Complete, DownloadStatus.Absent)) {
                library.status(deep).value = stopped
                val downloads = downloads()
                downloads.cancel(ModelEntry.downloading(deep, null))
                runCurrent()
                assertNotNull(downloads.question.value)
                library.status(deep).value = ended
                runCurrent()
                assertNull("$ended", downloads.question.value)
                library.status(deep).value = DownloadStatus.Downloading(400_000_000, 3_400_000_000, 10, 90)
                runCurrent()
                assertNull("the next download isn't asked about", downloads.question.value)
            }
        }

    /** The answer can come before the question has gone: cancelling would delete the model that has just landed. */
    @Test fun anAnswerThatComesAfterTheDownloadEndedCancelsNothing() =
        runTest {
            library.queue.value = listOf(deep)
            for (ended in listOf(DownloadStatus.Complete, DownloadStatus.Absent)) {
                library.status(deep).value = stopped
                val downloads = downloads()
                downloads.cancel(ModelEntry.downloading(deep, null))
                library.status(deep).value = ended
                assertNotNull("it is still asked", downloads.question.value)
                downloads.confirm()
                assertEquals("$ended", emptyList<Any>(), library.cancelled)
                assertNull(downloads.question.value)
            }
        }

    /** The worker tries it again by itself, so it goes on arriving here as it does on Downloads. */
    @Test fun aDownloadTheWorkerTriesAgainIsNotAStoppedOne() =
        runTest {
            library.queue.value = listOf(deep)
            library.status(deep).value = stopped
            library.running.value = deep
            val downloads = downloads()
            downloads.toggle(ModelEntry.downloading(deep, null))
            assertEquals("its ring pauses it", listOf(deep), library.paused)
            downloads.cancel(ModelEntry.downloading(deep, null))
            assertNull("its cross doesn't ask", downloads.question.value)
            assertEquals(listOf(deep), library.cancelled)
        }

    private val stopped =
        DownloadStatus.Failed(DownloadFailure(DownloadFailure.Kind.Network, retryable = true), 1_000_000, 3_400_000_000)

    @Test fun aCancelThatCantStopTheWorkSaysSo() =
        runTest {
            library.cancels = false
            val downloads = downloads()
            downloads.cancel(deep)
            runCurrent()
            assertEquals(
                listOf(Problem("Couldn't cancel the download of Qwen3.5 4B.".asUiText(), "Try again.".asUiText())),
                problems.map { it.inEnglish },
            )
        }
}
