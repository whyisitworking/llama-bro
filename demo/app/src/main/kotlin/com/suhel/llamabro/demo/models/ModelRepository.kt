package com.suhel.llamabro.demo.models

import android.util.Log
import com.suhel.llamabro.demo.data.SettingsRepository
import com.suhel.llamabro.demo.data.db.HubCacheDao
import com.suhel.llamabro.demo.models.DownloadFailure.Kind
import com.suhel.llamabro.hub.CachedModel
import com.suhel.llamabro.hub.DownloadState
import com.suhel.llamabro.hub.HfModel
import com.suhel.llamabro.hub.LlamaBroHub
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.flow.runningReduce
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import java.util.concurrent.ConcurrentHashMap

/**
 * A model on the phone. [name] is its own name (the catalog's, else tidied from its repo); never a nickname.
 * [sizeBytes] is its model file's (what decoding reads, the speed's measure); [readerBytes] its image reader's, the
 * catalog's, else the repo's cached listing's for this quant, 0 for none or not known. [totalBytes] is the one size
 * shown everywhere (models-page design §7) and what memory holds.
 */
data class LibraryModel(
    val key: HfModel,
    val name: String,
    val sizeBytes: Long,
    val lastUsed: Long?,
    val isDefault: Boolean,
    val readerBytes: Long = 0,
    /** A chat can use it ([isChatModel]): the switcher, the Server page and its card's "Chat with" offer only these. */
    val chats: Boolean = isChatModel(key),
) {
    val totalBytes: Long get() = sizeBytes + readerBytes
}

/**
 * The models on the phone and the download queue, as a model's card reads and drives them. [ModelRepository] in the
 * app; a test fakes it with plain flows.
 */
interface ModelLibrary {
    val library: Flow<List<LibraryModel>>
    val downloading: Flow<List<HfModel>>
    val records: Flow<Map<HfModel, DownloadRecord>>

    /** The download handed to the worker now, the one every other waits behind; null when none runs. */
    val running: StateFlow<HfModel?>

    fun state(model: HfModel): StateFlow<DownloadStatus>

    fun get(model: HfModel, record: DownloadRecord? = null)

    fun pause(model: HfModel)

    fun cancel(model: HfModel): Deferred<Boolean>

    /** Deletes [model] from the phone; false when its download's work couldn't be told to stop. */
    suspend fun remove(model: HfModel): Boolean
}

/**
 * The models on the phone and their downloads, over the SDK's hub (D70). `pause` stops the work and keeps the hub's
 * partial; `get` starts it again and the hub resumes; `cancel` stops it and deletes the partial. [host], when given, is
 * released before a model it holds is removed. [lastUsed] is when each model (by key) last answered in a chat; a model
 * absent from it was never used. A download runs in the SDK's worker (`llamabro-hub-work`, D75) on this same hub, so
 * its progress is the hub's, and the library lists the model once the hub says it is complete.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class ModelRepository(
    private val hub: LlamaBroHub,
    private val settings: SettingsRepository,
    private val scheduler: DownloadScheduler,
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO),
    private val host: ModelInUse? = null,
    lastUsed: Flow<Map<String, Long>> = flowOf(emptyMap()),
    /** The models wholly on the phone; a test counts the scans here. */
    private val installed: suspend () -> List<CachedModel> = { hub.installed() },
    /** Where a download's [DownloadRecord] is kept; without it (a test that doesn't care) nothing is recorded. */
    private val recordsDao: HubCacheDao? = null,
) : ModelLibrary {
    // external event: a model arrived or went; a counter, since the cache can't be observed
    private val changes = MutableStateFlow(0)

    private class Scan(val version: Int, val entries: List<CachedModel>)

    /**
     * The cache, scanned once per [changed] for every collector (the shell, each open chat, the library screen), not
     * once per collector. Tagged with the version it read, so a collector after [changed] waits for the new scan.
     */
    private val scan: StateFlow<Scan?> =
        changes
            .map { version -> Scan(version, installed()) }
            .stateIn(scope, SharingStarted.Eagerly, null)

    override val library: Flow<List<LibraryModel>> =
        combine(
            scan
                .filterNotNull()
                .filter { it.version == changes.value }
                .flatMapLatest { scanned -> listings(scanned.entries).map { scanned to it } },
            settings.settings.map { it.defaultModel }.distinctUntilChanged(),
            lastUsed.distinctUntilChanged(),
            settings.modelSenses.distinctUntilChanged(),
        ) { (scanned, listings), defaultKey, used, headers ->
            scanned.entries
                .map { entry ->
                    LibraryModel(
                        key = entry.model,
                        name = Names.of(entry.model),
                        sizeBytes = entry.sizeBytes,
                        lastUsed = used[entry.model.toString()],
                        isDefault = entry.model.toString() == defaultKey,
                        readerBytes = readerOf(entry.model, listings),
                        chats = isChatModel(entry.model, headers[entry.model.toString()]),
                    )
                }.sortedWith(compareByDescending<LibraryModel> { it.lastUsed ?: 0L }.thenBy { it.name })
        }.distinctUntilChanged()

    /**
     * The cached listings of the scanned models' repos the catalog doesn't know, by lowercase repo: one query for the
     * whole library, which follows the cache, so a listing fetched later gives a row its
     * reader without a rescan.
     */
    private fun listings(entries: List<CachedModel>): Flow<Map<String, List<RepoFile>>> {
        val dao = recordsDao ?: return flowOf(emptyMap())
        val repos =
            entries
                .map { it.model.repo }
                .filter {
                    Catalog.byRepo(
                        it,
                    ) == null
                }.map { it.lowercase() }
                .distinct()
        if (repos.isEmpty()) return flowOf(emptyMap())
        return dao
            .filesOf(repos)
            .map { rows ->
                rows.associate { row ->
                    row.repo to
                        runCatching {
                            FILES_JSON.decodeFromString(
                                filesSerializer,
                                row.filesJson,
                            )
                        }.getOrDefault(emptyList())
                }
            }.distinctUntilChanged()
    }

    /**
     * The image reader that came with [model]: the hub keeps its file beside the model's but lists only the model's
     * size, so the catalog's figure, else the repo's cached listing's for this quant; 0 when neither knows.
     */
    private fun readerOf(model: HfModel, listings: Map<String, List<RepoFile>>): Long {
        Catalog.byRepo(model.repo)?.let { return it.mmprojBytes }
        val files = listings[model.repo.lowercase()] ?: return 0
        return files.firstOrNull { it.quant.equals(model.tag, ignoreCase = true) }?.encoderBytes ?: 0
    }

    /**
     * The downloads under way or paused, started here and not yet finished or cancelled, oldest first. The hub keeps a
     * partial file but has no list of them, so the app keeps the keys (settings), and each one's state is [state].
     */
    override val downloading: Flow<List<HfModel>> =
        settings.settings.map { it.pendingDownloads }.distinctUntilChanged().map { keys ->
            keys.sorted().mapNotNull { runCatching { HfModel.parse(it) }.getOrNull() }
        }

    /** [model]'s record while it downloads; null before Get gave one, and after it landed or was cancelled. */
    fun record(model: HfModel): Flow<DownloadRecord?> =
        recordsDao?.record(model.toString())?.map { it?.toRecord() } ?: flowOf(null)

    /** Every download's record, by model, oldest first. */
    override val records: Flow<Map<HfModel, DownloadRecord>> =
        recordsDao?.records()?.map { rows -> rows.mapNotNull { it.toRecord() }.associateBy { it.model } }
            ?: flowOf(emptyMap())

    /**
     * One download at a time (F89: one transfer ran about twice as fast as four on the phone; demo design §6). The
     * SDK's worker runs each Get as work of its own, so the queue is kept here: [active] is the download handed to the
     * worker, and [waiting] the ones after it, oldest first. Every change to the queue is one step on [steps], run in
     * the order asked, so a Pause and a Resume tapped quickly can't both start a download. At start the queue is
     * rebuilt from the pending downloads and WorkManager's work ([restore]), so it carries on after a restart.
     */
    private val steps = Channel<suspend () -> Unit>(Channel.UNLIMITED)

    // engine's own source: the download queue's running item
    private val active = MutableStateFlow<Run?>(null)
    private var runs = 0L

    override val running: StateFlow<HfModel?> =
        active.map { it?.model }.distinctUntilChanged().stateIn(scope, SharingStarted.Eagerly, null)

    /**
     * One hand-over of [model] to the worker. An end is tied to the run it came from, so the late end of a run a Pause
     * stopped can't end the run a Resume started after it (both are the same model's work). A [restored] run's work was
     * seen running when the app started, so its end is seen even if it came before the watch did.
     */
    private data class Run(val model: HfModel, val number: Long, val restored: Boolean = false)

    private val waiting = mutableListOf<HfModel>()

    /** The deletions of one model's files under way, and what was asked of it meanwhile, in the order asked. */
    private class Deleting {
        var count = 0
        val after = mutableListOf<suspend () -> Unit>()
    }

    /** The models whose files are being deleted; read and changed only by [steps]. */
    private val deleting = mutableMapOf<HfModel, Deleting>()

    private fun step(block: suspend () -> Unit) {
        steps.trySend(block)
    }

    /**
     * A step on [model]'s download. While its files are being deleted it waits for that to end, so a new download isn't
     * deleted or forgotten with the old one; the other models' steps go on.
     */
    private fun stepOn(model: HfModel, block: suspend () -> Unit) {
        step {
            val now = deleting[model]
            if (now == null) block() else now.after += block
        }
    }

    /** Runs [block] as a step and waits for it; false when it failed, which leaves the queue as it was. */
    private suspend fun stepAndWait(block: suspend () -> Unit): Boolean {
        val done = CompletableDeferred<Boolean>()
        steps.send {
            try {
                block()
                done.complete(true)
            } finally {
                done.complete(false)
            }
        }
        return done.await()
    }

    /**
     * Starts the download, or queues it behind the one running; does nothing when every file of the model is on the
     * phone. A model only partly there (its image reader still missing, say) is downloaded, which resumes it. A
     * [record] is kept until the model lands or is cancelled; a Get without one (Resume, Retry, a saved token) keeps
     * the record already there.
     */
    override fun get(model: HfModel, record: DownloadRecord?) {
        stepOn(model) {
            if (!hub.isInstalled(model)) {
                if (record != null) keep(record)
                settings.addPendingDownload(model.toString())
                settings.setDownloadPaused(model.toString(), false)
                settings.setDownloadNeedsToken(model.toString(), false)
                when (active.value?.model) {
                    null, model -> start(model)

                    // again for the one running: a Retry after a failed try

                    else -> if (model !in waiting) waiting += model
                }
            }
        }
    }

    private suspend fun keep(record: DownloadRecord) {
        val dao = recordsDao ?: return
        val first = dao.record(record.model.toString()).first()?.startedAt
        dao.putRecord(record.toEntity(startedAt = first ?: System.currentTimeMillis()))
    }

    /** [model] no longer downloads: it leaves the queue, and when it was the one running the next one starts. */
    private fun finish(model: HfModel) {
        waiting -= model
        if (active.value?.model == model) {
            active.value = null
            waiting.removeFirstOrNull()?.let(::start)
        }
    }

    private fun start(model: HfModel) {
        active.value = Run(model, ++runs)
        scheduler.enqueue(model)
    }

    /**
     * [run]'s work ended, or the hub has it complete ([completed]). An end that is not a completion (the notification's
     * Cancel, the worker giving up) leaves the download paused, as the person saw it stop, so the next launch does not
     * start it again unasked (D64); Resume or Retry does. An end of a run since replaced changes nothing.
     */
    private suspend fun ended(run: Run, completed: Boolean) {
        if (active.value != run) return
        if (!completed && !hub.isInstalled(run.model)) {
            val key = run.model.toString()
            settings.setDownloadPaused(key, true)
            // the hub keeps why only in this process: a token saved after a restart must still find it refused
            if (refusedForToken(run.model)) settings.setDownloadNeedsToken(key, true)
        }
        finish(run.model)
    }

    private fun refusedForToken(model: HfModel): Boolean =
        (DownloadStatus.of(hub.progress(model).value) as? DownloadStatus.Failed)?.failure?.kind == Kind.Unauthorized

    /**
     * The queue as the last process left it: of the pending downloads not paused and not yet on the phone, the one
     * whose work WorkManager still runs is [active] (another found running is stopped and queued, one at a time), and
     * the rest wait, in the order [downloading] lists them; with none running the first of them starts.
     */
    private suspend fun restore() {
        val saved = settings.settings.first()
        val keys = saved.pendingDownloads.sorted().mapNotNull { runCatching { HfModel.parse(it) }.getOrNull() }
        for (key in keys) {
            if (key.toString() in saved.pausedDownloads || hub.isInstalled(key)) continue
            val scheduled = scheduler.isScheduled(key)
            when {
                scheduled && active.value == null -> {
                    active.value = Run(key, ++runs, restored = true)
                }

                scheduled -> {
                    scheduler.cancel(key)
                    waiting += key
                }

                else -> {
                    waiting += key
                }
            }
        }
        if (active.value == null) waiting.removeFirstOrNull()?.let(::start)
    }

    /**
     * A token was saved: the downloads Hugging Face refused for want of one start again, whether refused in this
     * process or recorded as refused before a restart.
     */
    fun tokenSaved() {
        scope.launch {
            val saved = settings.settings.first()
            saved.pendingDownloads
                .mapNotNull { runCatching { HfModel.parse(it) }.getOrNull() }
                .filter { it.toString() in saved.downloadsNeedingToken || refusedForToken(it) }
                .forEach(::get)
        }
    }

    /**
     * Stops the work and keeps the partial: the state reads `Partial` (a download that hadn't started too, with no
     * bytes), it stays paused across a restart, and `get` resumes it. The next one waiting starts.
     */
    override fun pause(model: HfModel) {
        stepOn(model) {
            scheduler.cancel(model)
            settings.setDownloadPaused(model.toString(), true)
            finish(model)
        }
    }

    /**
     * Stops the work and deletes what had arrived, on the repository's scope. False when the work couldn't be told to
     * stop (it may still be writing, so its files stay) or its files couldn't be deleted: the row stays, and the
     * screen says so.
     */
    override fun cancel(model: HfModel): Deferred<Boolean> =
        scope.async {
            deleteAfterStopping(model) {
                awaitStopped(model)
                delete(model)
            }
        }

    /**
     * Deletes a model from the phone: out of memory first, where nothing loads it again before its files are gone
     * ([ModelInUse.removing]), and it is no longer the default. Deleting a model a reply is streaming from waits for
     * that reply to end. False as for [cancel]: the model stays listed.
     */
    override suspend fun remove(model: HfModel): Boolean {
        val removed =
            deleteAfterStopping(model) {
                val files: suspend () -> Unit = {
                    awaitStopped(model)
                    delete(model)
                }
                if (host == null) files() else host.removing(model, files)
            }
        if (removed && settings.settings.first().defaultModel == model.toString()) settings.pinDefault(null)
        return removed
    }

    /**
     * Stops [model]'s work, runs [files], which deletes its files, and forgets its download. What is asked of [model]
     * meanwhile waits ([stepOn]), except that a newer deletion takes its place. False, with the download kept and left
     * paused, when the work couldn't be told to stop or [files] failed.
     */
    private suspend fun deleteAfterStopping(model: HfModel, files: suspend () -> Unit): Boolean {
        // both are steps, so the end follows the beginning even when this is cancelled between the two
        var begun = false
        try {
            val stopped =
                stepAndWait {
                    scheduler.cancel(model)
                    finish(model)
                    deleting.getOrPut(model, ::Deleting).apply {
                        count++
                        after.clear()
                    }
                    begun = true
                }
            if (!stopped) return false
            if (!deleted(model, files)) return false
            settings.removePendingDownloads(listOf(model.toString()))
            recordsDao?.deleteRecord(model.toString())
            changed()
            return true
        } finally {
            step { if (begun) endDeleting(model) }
        }
    }

    /** Runs [files]; false when it failed. Its download then stays as the person stopped it, also at the next start. */
    private suspend fun deleted(model: HfModel, files: suspend () -> Unit): Boolean =
        try {
            files()
            true
        } catch (e: CancellationException) {
            throw e
        } catch (
            @Suppress("TooGenericExceptionCaught") e: Exception,
        ) {
            // the hub's locks and files can fail in many ways, and the person is told the same for each
            Log.w("ModelRepository", "files weren't deleted: ${e.javaClass.simpleName}")
            val key = model.toString()
            if (key in settings.settings.first().pendingDownloads) settings.setDownloadPaused(key, true)
            false
        }

    // a step
    private suspend fun endDeleting(model: HfModel) {
        val ended = deleting.getValue(model)
        ended.count--
        if (ended.count > 0) return
        deleting -= model
        ended.after.forEach { next -> attempt { next() } }
    }

    /** One mapped state per model for the life of the repository; the hub's own state flows live that long too. */
    private val states = ConcurrentHashMap<HfModel, StateFlow<DownloadStatus>>()

    /** [model]'s download as the screens read it; one paused before any byte arrived reads `Partial` with none. */
    override fun state(model: HfModel): StateFlow<DownloadStatus> =
        states.computeIfAbsent(model) {
            val source = hub.progress(model)
            val paused = settings.settings.map { now -> model.toString() in now.pausedDownloads }.distinctUntilChanged()
            combine(source.map(DownloadStatus::of), paused) { status, isPaused ->
                if (isPaused && status == DownloadStatus.Absent) DownloadStatus.Partial(0, 0) else status
            }.runningReduce(::keepArrived)
                .stateIn(scope, SharingStarted.Eagerly, DownloadStatus.of(source.value))
        }

    init {
        // the worker tells no one when it ends; the hub's state does, in this process: a download started here that
        // completes puts its model in the library (a worker that ends while the app is gone is found by the next scan)
        scope.launch {
            downloading
                .flatMapLatest { keys ->
                    if (keys.isEmpty()) {
                        emptyFlow()
                    } else {
                        keys.map { key -> hub.progress(key).filter { it == DownloadState.Complete } }.merge()
                    }
                }.collect { changed() }
        }
        // one step at a time, in the order asked; a step that fails leaves the queue as it was and the next one runs
        scope.launch { for (next in steps) attempt { next() } }
        step(::restore)
        // the download running ends when its work does (succeeded, failed for good, or cancelled from outside the app:
        // the notification's Cancel) or when the hub has it complete, whichever is seen first, including a completion
        // already there when the watch starts; a try the worker retries is still queued, so it keeps its place
        scope.launch {
            active
                .filterNotNull()
                .flatMapLatest { run ->
                    merge(
                        scheduler.ends(run.model, seenRunning = run.restored).map { false },
                        hub.progress(run.model).filter { it == DownloadState.Complete }.map { true },
                    ).map { completed -> run to completed }
                }.collect { (run, completed) -> step { ended(run, completed) } }
        }
    }

    /** A model arrived or went: the library scans the hub again. */
    internal fun changed() {
        changes.update { it + 1 }
        scope.launch {
            val onPhone = installed().map { it.model.toString() }.toSet()
            val finished =
                settings.settings
                    .first()
                    .pendingDownloads
                    .filter { it in onPhone }
            settings.landDownloads(finished)
            finished.forEach { recordsDao?.deleteRecord(it) }
        }
    }

    /**
     * One deletion at a time: two removes of one model (tapped twice, or Cancel beside Remove) would otherwise delete
     * the same files at once, and the second meets them gone mid-way.
     */
    private val deletions = Mutex()

    private suspend fun delete(model: HfModel) {
        deletions.withLock { hub.delete(model) }
    }

    /** After the work is told to stop, a running transfer takes a moment to let go of its files. */
    private suspend fun awaitStopped(model: HfModel) {
        withTimeoutOrNull(STOP_WAIT_MILLIS) { hub.progress(model).first { it !is DownloadState.Downloading } }
    }

    private companion object {
        /** Builder's call, settled here: a cancelled transfer stops within a second or two. */
        const val STOP_WAIT_MILLIS = 5_000L
    }
}

/**
 * A failure keeps what had arrived before it: the hub's failed state carries no bytes, and the row and the card say
 * "0.9 of 3.4 GB kept" with a frozen ring.
 */
internal fun keepArrived(last: DownloadStatus, next: DownloadStatus): DownloadStatus {
    if (next !is DownloadStatus.Failed || next.bytesDone > 0) return next
    return when (last) {
        is DownloadStatus.Downloading -> next.copy(bytesDone = last.bytesDone, bytesTotal = last.bytesTotal)
        is DownloadStatus.Partial -> next.copy(bytesDone = last.bytesDone, bytesTotal = last.bytesTotal)
        is DownloadStatus.Failed -> next.copy(bytesDone = last.bytesDone, bytesTotal = last.bytesTotal)
        else -> next
    }
}

private val FILES_JSON = Json { ignoreUnknownKeys = true }
private val filesSerializer = ListSerializer(RepoFile.serializer())
