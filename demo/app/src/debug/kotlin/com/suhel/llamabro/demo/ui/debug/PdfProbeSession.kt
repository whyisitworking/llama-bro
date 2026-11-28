package com.suhel.llamabro.demo.ui.debug

import android.net.Uri
import android.util.Log
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** How far a file's current run has got: run 1 is the cold one, run 2 the warm one. */
data class PdfProbeProgress(val run: Int, val pagesDone: Int, val pages: Int)

/** One file's line on the screen. */
sealed interface PdfProbeRow {
    val file: PdfProbeFile

    /** Picked, and waiting for the files before it. */
    data class Queued(override val file: PdfProbeFile) : PdfProbeRow

    data class Running(override val file: PdfProbeFile, val progress: PdfProbeProgress?) : PdfProbeRow

    data class Finished(override val file: PdfProbeFile, val record: PdfProbeRecord) : PdfProbeRow
}

/** Measures one PDF: a cold run, then an immediate warm one. Saving what it read is the caller's. */
class PdfProbeRunner internal constructor(
    private val reader: PlatformPdfText,
    private val coldClaim: ColdClaim = processColdClaim,
    private val sample: () -> PssSample = PssSample::now,
) {
    suspend fun measure(file: PdfProbeFile, onProgress: (PdfProbeProgress) -> Unit): PdfProbeOutcome {
        val base = PdfProbeRecord(file.name, file.bytes, firstInProcess = coldClaim.claim())

        suspend fun run(number: Int) =
            reader.extract(file.uri, sampleOpen = number == 1) { done, total ->
                onProgress(PdfProbeProgress(number, done, total))
            }

        // sampling is a blocking call, and a collection first keeps the previous file's garbage out of the baseline
        val before =
            withContext(Dispatchers.IO) {
                Runtime.getRuntime().gc()
                sample()
            }
        val cold = run(1)
        // the same collection as before the run, so what the sample holds is what the read left, not loose garbage
        val after =
            withContext(Dispatchers.IO) {
                Runtime.getRuntime().gc()
                sample()
            }
        if (cold !is PdfTextResult.Extracted) return PdfProbeOutcome(base.failedWith(cold))
        val warm = run(2)
        if (warm !is PdfTextResult.Extracted) return PdfProbeOutcome(base.failedWith(warm, "Second run: "))
        return PdfProbeOutcome(
            PdfProbeRecord(
                name = file.name,
                bytes = file.bytes,
                pages = cold.pages,
                items = cold.items,
                characters = cold.characters,
                openMillis = cold.openMillis,
                firstPageMillis = cold.firstPageMillis,
                coldMillis = cold.totalMillis,
                warmMillis = warm.totalMillis,
                firstInProcess = base.firstInProcess,
                pssBefore = before,
                pssOpen = checkNotNull(cold.openSample) { "the cold run was asked for a memory sample" },
                pssAfter = after,
                noText = cold.text.isBlank(),
            ),
            cold.text,
        )
    }
}

private fun PdfProbeRecord.failedWith(result: PdfTextResult, detailPrefix: String = "") =
    when (result) {
        is PdfTextResult.Unsupported -> copy(error = result.reason)
        is PdfTextResult.Failed -> copy(error = result.reason, errorDetail = detailPrefix + result.detail)
        is PdfTextResult.Extracted -> error("not a failure")
    }

/**
 * The picked files from the first to the last, measured one at a time and saved as they finish. A failure of one file
 * (its details, its read, its save) is that file's row and the rest go on. Picks are serialised, and [picks] counts
 * a pick from the moment it is made.
 */
class PdfProbeSession(
    private val describe: (Uri) -> PdfProbeFile,
    private val runner: PdfProbeRunner,
    private val store: PdfProbeStore,
    private val device: PdfProbeDevice,
) {
    private val mutableRows = MutableStateFlow<List<PdfProbeRow>>(emptyList())
    private val pending = MutableStateFlow(0)
    private val turn = Mutex()

    /** The picked files, oldest first; a new pick adds to them. */
    val rows: StateFlow<List<PdfProbeRow>> = mutableRows.asStateFlow()

    /** How many picks have been made and not yet saved: above zero from the moment of a pick, before any work. */
    val picks: StateFlow<Int> = pending.asStateFlow()

    private val mutablePickStart = MutableStateFlow(0)

    /** Where the current pick's rows begin in [rows]: a new pick is only offered when none is running. */
    val pickStart: StateFlow<Int> = mutablePickStart.asStateFlow()

    suspend fun run(uris: List<Uri>) {
        if (pending.value == 0) mutablePickStart.value = mutableRows.value.size
        pending.update { it + 1 }
        try {
            turn.withLock {
                val resolved = withContext(Dispatchers.IO) { uris.map(::resolve) }
                mutableRows.update { rows -> rows + resolved.map { (file, _) -> PdfProbeRow.Queued(file) } }
                for ((file, problem) in resolved) measureAndSave(file, problem)
            }
        } finally {
            pending.update { it - 1 }
        }
    }

    private fun resolve(uri: Uri): Pair<PdfProbeFile, Throwable?> =
        runCatching<Pair<PdfProbeFile, Throwable?>> { describe(uri) to null }
            .getOrElse { PdfProbeFile(uri, uri.lastPathSegment ?: "document", UNKNOWN_SIZE) to it }

    private suspend fun measureAndSave(file: PdfProbeFile, problem: Throwable?) {
        setRow(file, PdfProbeRow.Running(file, null))
        val outcome =
            if (problem != null) {
                PdfProbeOutcome(file.failure(problem))
            } else {
                attempt { runner.measure(file) { setRow(file, PdfProbeRow.Running(file, it)) } }
                    .getOrElse { PdfProbeOutcome(file.failure(it)) }
            }
        val record =
            attempt { store.append(outcome.record, outcome.text, device) }
                .getOrElse { outcome.record.copy(error = SAVE_FAILED, errorDetail = it.detail()) }
        setRow(file, PdfProbeRow.Finished(file, record))
        Log.i(TAG, record.logLine())
    }

    private fun setRow(file: PdfProbeFile, row: PdfProbeRow) {
        mutableRows.update { rows -> rows.map { if (it.file === file) row else it } }
    }

    private fun PdfProbeFile.failure(cause: Throwable) =
        PdfProbeRecord(name, bytes, error = UNREADABLE, errorDetail = cause.detail())

    private fun Throwable.detail() = message ?: javaClass.simpleName

    /** Runs [block], handing a failure back as a result; cancelling is not a failure, and goes on up. */
    private inline fun <T> attempt(block: () -> T): Result<T> =
        runCatching(block).onFailure { if (it is CancellationException) throw it }

    private companion object {
        const val TAG = "PdfProbe"
        const val UNREADABLE = "Couldn't read this PDF."
        const val SAVE_FAILED = "Couldn't save the results to the app's folder."
    }
}
