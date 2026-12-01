package com.suhel.llamabro.demo.ui.debug

import android.content.Context
import android.net.Uri
import androidx.core.net.toUri
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.suhel.llamabro.demo.library.PageSource
import com.suhel.llamabro.demo.library.PdfReadPath
import com.suhel.llamabro.demo.library.pdfReadPath
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import java.io.File
import java.io.IOException
import java.util.Collections
import java.util.concurrent.CountDownLatch

/**
 * What can be checked on the host: which reader a phone gets, the run-1 and run-2 flow over a fake document, what a
 * failure of one file does to the rest, how results are saved and merged, and how the lines read. Real PDF parsing needs
 * the platform's renderer (a Mainline module Robolectric doesn't carry), so reading a real document is checked on the
 * phone.
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35])
class PdfProbeTest {
    @get:Rule val folder = TemporaryFolder()

    private val device = PdfProbeDevice("17", 37, 13, "PdfRenderer")

    /** A document of [pages] (each a list of text contents) that counts its closes and may fail at [failAt]. */
    private class FakeSource(
        private val pages: List<List<String>>,
        private val failAt: Int? = null,
        private val failure: () -> Throwable = { IllegalStateException("page is gone") },
        private val onText: (Int) -> Unit = {},
    ) : PageSource {
        var closes = 0
        override val pageCount get() = pages.size

        override fun textOf(index: Int): List<String> {
            onText(index)
            if (index == failAt) throw failure()
            return pages[index]
        }

        override fun close() {
            closes++
        }
    }

    private fun reader(open: (Uri) -> PageSource, dispatcher: CoroutineDispatcher = Dispatchers.Unconfined) =
        PlatformPdfText(PdfReadPath.Renderer, open, dispatcher, sample = { PssSample(7, 7) })

    private fun runner(open: (Uri) -> PageSource, claim: ColdClaim = ColdClaim()) =
        PdfProbeRunner(reader(open), claim, sample = { PssSample(1, 1) })

    private val uri = "content://docs/a.pdf".toUri()
    private val file = PdfProbeFile(uri, "a.pdf", 2_000)
    private val threePages = listOf(listOf("alpha", "beta"), listOf("gamma"), emptyList())

    // the reader's choice

    @Test fun androidFifteenAndLaterUseThePlatformRenderer() {
        assertEquals(PdfReadPath.Renderer, pdfReadPath(sdkInt = 35, sExtension = 0))
        assertEquals(PdfReadPath.Renderer, pdfReadPath(sdkInt = 37, sExtension = 21))
    }

    @Test fun androidTwelveToFourteenNeedExtension13() {
        for (sdk in 31..34) {
            assertEquals(PdfReadPath.PreV, pdfReadPath(sdk, sExtension = 13))
            assertEquals(PdfReadPath.PreV, pdfReadPath(sdk, sExtension = 15))
            val refused = pdfReadPath(sdk, sExtension = 12) as PdfReadPath.Unsupported
            assertTrue(refused.reason, "extension S 13" in refused.reason && "has 12" in refused.reason)
        }
    }

    @Test fun androidElevenAndEarlierHaveNoReader() {
        for (sdk in listOf(29, 30)) {
            val refused = pdfReadPath(sdk, sExtension = 99) as PdfReadPath.Unsupported
            assertTrue(refused.reason, "API $sdk" in refused.reason)
        }
    }

    // names

    @Test fun textNamesCarryTheirPlaceAndASafeStem() {
        assertEquals("001-Annual-report_2024.txt", textFileName(1, "Annual-report_2024.pdf"))
        assertEquals("012-Q3_results.txt", textFileName(12, "Q3 results.PDF"))
    }

    @Test fun textNamesCannotLeaveTheFolderOrCollide() {
        assertEquals("002-_etc_passwd.txt", textFileName(2, "../etc/passwd"))
        assertEquals("003-document.txt", textFileName(3, "日本語の本.pdf"))
        assertEquals("004-document.txt", textFileName(4, "..."))
        assertNotEquals(textFileName(1, "a.pdf"), textFileName(2, "a.pdf"))
        assertEquals(100, sanitisedStem("a".repeat(300)).length)
    }

    // the store

    private val directory get() = folder.root.resolve("pdf-probe")

    private fun append(record: PdfProbeRecord, text: String?, into: File = directory) =
        runBlocking { PdfProbeStore(into).append(record, text, device) }

    private fun saved(from: File = directory): PdfProbeResults =
        Json.decodeFromString(PdfProbeResults.serializer(), from.resolve(PdfProbeStore.RESULTS_FILE).readText())

    @Test fun resultsAreMergedAcrossLaunchesAndTextFilesNeverOverwrite() {
        val first = append(PdfProbeRecord("paper.pdf", 1), "one")
        // a second launch: a new store over the same folder, and the same file picked again
        val second = append(PdfProbeRecord("paper.pdf", 1), "two")
        append(PdfProbeRecord("scan.pdf", 2, error = "Couldn't read this PDF."), null)

        val results = saved()
        assertEquals(listOf("paper.pdf", "paper.pdf", "scan.pdf"), results.files.map { it.name })
        assertEquals(listOf("001-paper.txt", "002-paper.txt", null), results.files.map { it.textFile })
        assertEquals("one", directory.resolve(checkNotNull(first.textFile)).readText())
        assertEquals("two", directory.resolve(checkNotNull(second.textFile)).readText())
    }

    @Test fun aGapInTheNumberingDoesNotReuseAName() {
        directory.mkdirs()
        directory.resolve("005-paper.txt").writeText("kept")
        directory.resolve("002-paper.txt").writeText("kept too")
        val added = append(PdfProbeRecord("paper.pdf", 1), "new")

        assertEquals("006-paper.txt", added.textFile)
        assertEquals("kept", directory.resolve("005-paper.txt").readText())
        assertEquals("kept too", directory.resolve("002-paper.txt").readText())
    }

    @Test fun everyUnreadableResultsFileIsKeptAside() {
        directory.mkdirs()
        directory.resolve(PdfProbeStore.RESULTS_FILE).writeText("{ not json")
        append(PdfProbeRecord("a.pdf", 1), "text")
        // and a second one later: the first moved-aside file must survive it
        directory.resolve(PdfProbeStore.RESULTS_FILE).writeText("[ also not json")
        append(PdfProbeRecord("b.pdf", 1), "text")

        assertEquals("{ not json", directory.resolve("results.unreadable-1.json").readText())
        assertEquals("[ also not json", directory.resolve("results.unreadable-2.json").readText())
        assertEquals(listOf("b.pdf"), saved().files.map { it.name })
    }

    @Test fun aFileWithFieldsThisBuildDoesNotKnowStillMerges() {
        directory.mkdirs()
        directory.resolve(PdfProbeStore.RESULTS_FILE).writeText(
            """{"device":{"release":"17","sdkInt":37,"sExtension":13,"reader":"PdfRenderer"},""" +
                """"files":[{"name":"old.pdf","bytes":1,"noTextMillis":5}]}""",
        )
        append(PdfProbeRecord("new.pdf", 1), null)

        assertEquals(listOf("old.pdf", "new.pdf"), saved().files.map { it.name })
        assertFalse(directory.resolve("results.unreadable-1.json").exists())
    }

    @Test fun twoSessionsAppendingAtOnceKeepBothRecords() {
        val total = 8
        runBlocking {
            (1..total)
                .map { n ->
                    async(Dispatchers.Default) {
                        PdfProbeStore(directory).append(PdfProbeRecord("f$n.pdf", 1), "text $n", device)
                    }
                }.awaitAll()
        }
        val results = saved()
        assertEquals(total, results.files.size)
        assertEquals(
            total,
            results.files
                .mapNotNull { it.textFile }
                .toSet()
                .size,
        )
        assertEquals((1..total).map { "f$it.pdf" }.toSet(), results.files.map { it.name }.toSet())
    }

    // the run-1 and run-2 flow

    @Test fun aFileIsReadTwiceAndEachRunReportsItsPages() {
        val source = FakeSource(threePages)
        val progress = mutableListOf<PdfProbeProgress>()
        val outcome = runBlocking { runner({ source }).measure(file) { progress += it } }

        assertEquals(listOf(1, 1, 1, 2, 2, 2), progress.map { it.run })
        assertEquals(listOf(1, 2, 3, 1, 2, 3), progress.map { it.pagesDone })
        assertTrue(progress.all { it.pages == 3 })
        val record = outcome.record
        assertEquals(3, record.pages)
        assertEquals(3, record.items)
        assertEquals("alphabetagamma".length, record.characters)
        assertEquals("alpha\nbeta\n\ngamma\n\n", outcome.text)
        assertNull(record.error)
        assertFalse(record.noText)
        assertEquals(2, source.closes) // one close per run, and each run used the same source
        assertTrue(record.openMillis <= record.firstPageMillis && record.firstPageMillis <= record.coldMillis)
        assertEquals(7, record.pssOpen.totalPssKb)
        assertEquals(1, record.pssBefore.totalPssKb)
    }

    @Test fun aDocumentWithNoTextIsMarkedAsAScan() {
        val outcome = runBlocking { runner({ FakeSource(listOf(emptyList(), listOf(" "))) }).measure(file) {} }
        assertTrue(outcome.record.noText)
        assertEquals(1, outcome.record.characters)
    }

    @Test fun coldIsClaimedOncePerProcessNotPerRunner() {
        val claim = ColdClaim()
        val a = runBlocking { runner({ FakeSource(threePages) }, claim).measure(file) {} }
        val b = runBlocking { runner({ FakeSource(threePages) }, claim).measure(file) {} }
        assertTrue(a.record.firstInProcess)
        assertFalse(b.record.firstInProcess)
        assertTrue(ColdClaim().claim())
    }

    @Test fun aFailureOnTheSecondRunIsTheFilesError() {
        var opens = 0
        val outcome =
            runBlocking {
                runner({ if (++opens == 1) FakeSource(threePages) else throw IOException("boom") }).measure(file) {}
            }
        assertEquals("Couldn't read this PDF.", outcome.record.error)
        assertEquals("Second run: boom", outcome.record.errorDetail)
        assertNull(outcome.text)
    }

    @Test fun aFailingPageStillClosesTheDocument() {
        val source = FakeSource(threePages, failAt = 1)
        val result = runBlocking { reader({ source }).extract(uri) }
        assertEquals(PdfTextResult.Failed("Couldn't read this PDF.", "page is gone"), result)
        assertEquals(1, source.closes)
    }

    @Test fun aPasswordGetsItsOwnSentenceAndTheDetailStaysOutOfIt() {
        val source = FakeSource(threePages, failAt = 0, failure = { SecurityException("password required") })
        val failed = runBlocking { reader({ source }).extract(uri) } as PdfTextResult.Failed
        assertTrue(failed.reason, failed.reason.startsWith("Couldn't open this PDF: it needs a password"))
        assertFalse("password required" in failed.reason)
        assertEquals("password required", failed.detail)
    }

    @Test fun cancellingStopsBetweenPagesAndClosesTheDocument() {
        val scope = CoroutineScope(Job() + Dispatchers.Unconfined)
        val source = FakeSource(threePages, onText = { if (it == 0) scope.cancel() })
        val reading = scope.async { reader({ source }).extract(uri) }
        try {
            runBlocking { reading.await() }
            fail("a cancelled read must not return a result")
        } catch (expected: CancellationException) {
            assertEquals(1, source.closes)
        }
    }

    @Test fun anUnsupportedPhoneIsRefusedWithoutOpeningTheFile() {
        var opened = false
        val unsupported =
            PlatformPdfText(PdfReadPath.Unsupported("too old"), {
                opened = true
                FakeSource(emptyList())
            })
        assertEquals(PdfTextResult.Unsupported("too old"), runBlocking { unsupported.extract(uri) })
        assertFalse(opened)
    }

    @Test fun aFileThatCannotBeOpenedIsAFailureNotACrash() {
        val resolver = ApplicationProvider.getApplicationContext<Context>().contentResolver
        val result = runBlocking { PlatformPdfText.create(resolver, PdfReadPath.Renderer).extract(uri) }
        assertTrue(result.toString(), result is PdfTextResult.Failed)
    }

    // the session

    private fun session(
        describe: (Uri) -> PdfProbeFile = { PdfProbeFile(it, "${it.lastPathSegment}.pdf", 1_000) },
        open: (Uri) -> PageSource = { FakeSource(threePages) },
        dispatcher: CoroutineDispatcher = Dispatchers.Unconfined,
        directory: File = folder.root.resolve("pdf-probe"),
    ) = PdfProbeSession(
        describe,
        PdfProbeRunner(reader(open, dispatcher), ColdClaim(), sample = { PssSample(1, 1) }),
        PdfProbeStore(directory),
        device,
    )

    private fun errors(session: PdfProbeSession) = session.rows.value.map { (it as PdfProbeRow.Finished).record.error }

    @Test fun oneFileFailingAtEachStepDoesNotStopTheRest() {
        val uris =
            listOf(
                "content://docs/a",
                "content://docs/b",
                "content://docs/c",
                "content://docs/d",
            ).map { it.toUri() }
        val session =
            session(
                describe = {
                    when (it.lastPathSegment) {
                        "a" -> throw SecurityException("no grant")
                        else -> PdfProbeFile(it, "x", 1)
                    }
                },
                open = {
                    when (it.lastPathSegment) {
                        "c" -> throw UnsupportedOperationException("native")
                        else -> FakeSource(threePages)
                    }
                },
            )
        runBlocking { session.run(uris) }

        assertEquals(listOf("Couldn't read this PDF.", null, "Couldn't read this PDF.", null), errors(session))
        assertEquals(0, session.picks.value)
        val results = saved()
        assertEquals(4, results.files.size)
        assertEquals("no grant", results.files.first().errorDetail)
    }

    @Test fun aFailedSaveIsThatFilesError() {
        // a regular file where the results folder should be: nothing can be written under it
        val blocked = folder.newFile("blocked")
        val session = session(directory = blocked)
        runBlocking { session.run(listOf("content://docs/a".toUri())) }
        assertEquals(listOf("Couldn't save the results to the app's folder."), errors(session))
    }

    @Test fun aPickIsBusyBeforeAnyWorkAndPicksTakeTurns() {
        val gate = CountDownLatch(1)
        val events = Collections.synchronizedList(mutableListOf<String>())
        val session =
            session(
                describe = {
                    gate.await()
                    PdfProbeFile(it, it.lastPathSegment.orEmpty(), 1)
                },
                open = { uri ->
                    FakeSource(listOf(listOf("t")), onText = {
                        events += "start ${uri.lastPathSegment}"
                        Thread.sleep(20)
                        events += "end ${uri.lastPathSegment}"
                    })
                },
                dispatcher = Dispatchers.Default,
            )
        runBlocking {
            val first =
                launch(
                    Dispatchers.Default,
                    CoroutineStart.UNDISPATCHED,
                ) { session.run(listOf("content://d/a".toUri())) }
            val second =
                launch(
                    Dispatchers.Default,
                    CoroutineStart.UNDISPATCHED,
                ) { session.run(listOf("content://d/b".toUri())) }
            // busy at once, with the first pick's details still being read and nothing listed
            assertEquals(2, session.picks.value)
            assertTrue(session.rows.value.isEmpty())
            gate.countDown()
            first.join()
            second.join()
        }
        assertEquals(0, session.picks.value)
        // each file's two runs finish before the other file's start: no interleaving
        assertEquals(
            listOf("start a", "end a", "start a", "end a", "start b", "end b", "start b", "end b"),
            events.toList(),
        )
    }

    @Test fun aNewPickStartsItsOwnCount() {
        val session = session()
        val uris = listOf("content://d/a".toUri(), "content://d/b".toUri())
        runBlocking {
            session.run(uris)
            assertEquals(0, session.pickStart.value)
            session.run(uris)
        }
        assertEquals(2, session.pickStart.value)
        // the screen counts from there: the second pick's first file is "1 of 2", not "3 of 4"
        val second = session.rows.value.drop(session.pickStart.value)
        assertEquals(2, second.size)
        assertEquals(
            "Reading 1 of 2…",
            readingLabel(listOf(PdfProbeRow.Running(second[0].file, null), PdfProbeRow.Queued(second[1].file))),
        )
    }

    // what the screen says

    private val paper =
        PdfProbeRecord(
            "paper.pdf",
            2_215_480,
            pages = 15,
            characters = 39_870,
            openMillis = 14,
            firstPageMillis = 38,
            coldMillis = 412,
            warmMillis = 96,
            firstInProcess = true,
            pssBefore = PssSample(0, 180_000),
            pssOpen = PssSample(0, 205_000),
            pssAfter = PssSample(0, 183_000),
        )

    @Test fun aRowSaysWhatTheFileIsAndWhatReadingCost() {
        val nbsp = "\u00A0"
        assertEquals("15 pages · 39,870 characters · 2.2${nbsp}MB", paper.summaryLine())
        assertEquals(
            "First${nbsp}run${nbsp}412${nbsp}ms$nbsp(cold${nbsp}start) · Second${nbsp}run${nbsp}96${nbsp}ms · " +
                "First${nbsp}page${nbsp}38${nbsp}ms · Open${nbsp}14${nbsp}ms",
            paper.timingLine(),
        )
        assertEquals("Memory +24.4${nbsp}MB while open", paper.memoryLine())
    }

    @Test fun onlyTheFirstFileIsAColdStart() {
        assertFalse("cold start" in paper.copy(firstInProcess = false).timingLine())
    }

    @Test fun aScanKeepsTheSameThreeFieldsAndAFailureKeepsItsSize() {
        assertEquals(
            "1 page · 0 characters · 0.8\u00A0MB",
            PdfProbeRecord("s.pdf", 840_000, pages = 1, noText = true).summaryLine(),
        )
        assertEquals("Unknown size", PdfProbeRecord("f.pdf", UNKNOWN_SIZE).sizeLine())
        assertEquals("0.1\u00A0MB", PdfProbeRecord("f.pdf", 120_300, error = "x").sizeLine())
    }

    @Test fun theButtonCountsTheFilesBeingRead() {
        val file = PdfProbeFile(uri, "a.pdf", 1)
        val done = PdfProbeRow.Finished(file, PdfProbeRecord("a.pdf", 1))
        assertEquals("Reading…", readingLabel(emptyList()))
        assertEquals("Reading 1 of 2…", readingLabel(listOf(PdfProbeRow.Running(file, null), PdfProbeRow.Queued(file))))
        assertEquals(
            "Reading 2 of 3…",
            readingLabel(listOf(done, PdfProbeRow.Running(file, null), PdfProbeRow.Queued(file))),
        )
    }

    @Test fun resultsRoundTripThroughJson() {
        val results = PdfProbeResults(device, listOf(paper))
        val text = Json.encodeToString(PdfProbeResults.serializer(), results)
        assertEquals(results, Json.decodeFromString(PdfProbeResults.serializer(), text))
    }
}
