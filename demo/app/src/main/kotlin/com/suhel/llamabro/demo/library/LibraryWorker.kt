package com.suhel.llamabro.demo.library

import com.suhel.llamabro.rag.IndexMismatch
import com.suhel.llamabro.rag.IngestProgress
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Runs the library's imports, one at a time in the order they were added, and its rebuild, which runs alone. Imports
 * run in [scope], so leaving a page never stops one; [add] is one import's steps, and
 * tells its callback how far reading a PDF has come.
 *
 * Everything that reads or changes [activity] runs on [confined], one piece at a time, so each decision is made on the
 * state it changes. The steps themselves run elsewhere (cutting a long document would hold up a stop) and wait for
 * each step to be recorded: a stop comes before the last batch is recorded and nothing is committed, or comes after
 * it and is refused.
 */
internal class LibraryWorker(
    private val scope: CoroutineScope,
    private val add: (QueuedFile, onPage: suspend (PagesRead) -> Unit) -> Flow<IngestProgress>,
) {
    private val confined = Dispatchers.Default.limitedParallelism(1)

    private val _activity = MutableStateFlow(LibraryActivity())
    val activity: StateFlow<LibraryActivity> = _activity.asStateFlow()

    // the import under way; on [confined]
    private var importing: Job? = null

    /** Adds [file] to the queue, unless it is in it already; refused, as a failure, while a rebuild runs. */
    fun import(file: QueuedFile) {
        scope.launch(confined) {
            val now = _activity.value
            val work = now.work
            when {
                work is LibraryWork.Rebuild -> {
                    _activity.value = now.failing(file, ImportFailure.Reason.RebuildRunning)
                }

                file in now -> {
                    Unit
                }

                else -> {
                    _activity.value = now.without(file.id).copy(waiting = now.waiting + file).startingNext()
                    if (work == null) runImports()
                }
            }
        }
    }

    /** Takes the file with [id] out of the queue, or stops its import if it still can be. */
    fun cancel(id: String) {
        scope.launch(confined) {
            val now = _activity.value
            val work = now.work
            if (work is LibraryWork.Import && work.file.id == id) {
                if (work.stop == LibraryWork.Import.Stop.Possible) {
                    _activity.value = now.copy(work = work.copy(stop = LibraryWork.Import.Stop.Asked))
                    importing?.cancel()
                }
            } else {
                _activity.value = now.copy(waiting = now.waiting.filterNot { it.id == id })
            }
        }
    }

    /** Takes a failure off the list. */
    fun dismiss(id: String) {
        scope.launch(confined) { _activity.value = _activity.value.without(id) }
    }

    /**
     * Runs [steps], the rebuild, in the caller's coroutine.
     * @throws LibraryBusy while an import or another rebuild runs.
     */
    suspend fun rebuild(steps: Flow<IngestProgress>) =
        withContext(confined) {
            if (_activity.value.work != null) throw LibraryBusy("an import or a rebuild is under way")
            _activity.value = _activity.value.copy(work = LibraryWork.Rebuild())
            try {
                withContext(Dispatchers.Default) {
                    steps.collect { step -> record { LibraryWork.Rebuild(step) } }
                }
            } finally {
                _activity.value = _activity.value.copy(work = null)
            }
        }

    // on [confined], by whoever found no work under way, until nothing waits
    private suspend fun runImports() {
        while (true) {
            val work = _activity.value.work as? LibraryWork.Import ?: return
            val failure = run(work.file)
            val ended = _activity.value.copy(work = null)
            _activity.value = (if (failure == null) ended else ended.failing(work.file, failure)).startingNext()
        }
    }

    /** Imports [file] in a job of its own, which a stop cancels: why it failed, or null when it didn't. */
    private suspend fun run(file: QueuedFile): ImportFailure.Reason? {
        var failure: ImportFailure.Reason? = null
        val job = scope.launch(Dispatchers.Default) { failure = failureOf(file) }
        importing = job
        job.join()
        return failure
    }

    private suspend fun failureOf(file: QueuedFile): ImportFailure.Reason? =
        try {
            val onPage: suspend (PagesRead) -> Unit = { pages ->
                record { (it as LibraryWork.Import).copy(reading = pages) }
            }
            add(file, onPage).collect { step ->
                record { work ->
                    val import = work as LibraryWork.Import
                    if (step.canStop) import.copy(step = step) else import.copy(step = step, stop = TOO_LATE)
                }
            }
            null
        } catch (e: CancellationException) {
            throw e
        } catch (
            @Suppress("TooGenericExceptionCaught") e: Exception,
        ) {
            // a read that a stop interrupted can fail in its own way
            currentCoroutineContext().ensureActive()
            e.reason
        }

    // refuses the step once its job is cancelled, so a stop that came first ends the import before its commit
    private suspend fun record(change: (LibraryWork?) -> LibraryWork) =
        withContext(confined) {
            ensureActive()
            _activity.value = _activity.value.copy(work = change(_activity.value.work))
        }
}

private val TOO_LATE = LibraryWork.Import.Stop.TooLate

private operator fun LibraryActivity.contains(file: QueuedFile): Boolean =
    (work as? LibraryWork.Import)?.file?.id == file.id || waiting.any { it.id == file.id }

private fun LibraryActivity.without(id: String) = copy(failures = failures.filterNot { it.id == id })

private fun LibraryActivity.failing(file: QueuedFile, reason: ImportFailure.Reason): LibraryActivity =
    without(file.id).let { it.copy(failures = it.failures + ImportFailure(file.id, file.name, reason)) }

// in the same change that ends the one before it, so files never wait behind nothing
private fun LibraryActivity.startingNext(): LibraryActivity =
    if (work != null || waiting.isEmpty()) {
        this
    } else {
        copy(work = LibraryWork.Import(waiting.first()), waiting = waiting.drop(1))
    }

// the commit follows the last batch of passages at once
private val IngestProgress.canStop: Boolean
    get() =
        when (this) {
            is IngestProgress.Chunked -> chunks > 0
            is IngestProgress.Embedded -> done < of
            IngestProgress.Saved -> false
        }

private val Exception.reason: ImportFailure.Reason
    get() =
        when (this) {
            is ImportRefused -> {
                when (reason) {
                    ImportRefused.Reason.Unsupported -> ImportFailure.Reason.Unsupported
                    ImportRefused.Reason.TooLarge -> ImportFailure.Reason.TooLarge
                    ImportRefused.Reason.NoText -> ImportFailure.Reason.NoText
                    ImportRefused.Reason.Unreadable -> ImportFailure.Reason.Unreadable
                    ImportRefused.Reason.PdfTooLarge -> ImportFailure.Reason.PdfTooLarge
                    ImportRefused.Reason.PdfNoText -> ImportFailure.Reason.PdfNoText
                    ImportRefused.Reason.PdfProtected -> ImportFailure.Reason.PdfProtected
                    ImportRefused.Reason.NoPdfReader -> ImportFailure.Reason.NoPdfReader
                }
            }

            is EmbedderDoesNotFit -> {
                ImportFailure.Reason.NoMemory
            }

            is IndexMismatch -> {
                ImportFailure.Reason.NeedsRebuild
            }

            is LibraryBusy -> {
                ImportFailure.Reason.RebuildRunning
            }

            else -> {
                ImportFailure.Reason.Other
            }
        }
