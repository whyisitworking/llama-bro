package com.suhel.llamabro.demo.ui.models

import com.suhel.llamabro.demo.models.DeviceFacts
import com.suhel.llamabro.demo.models.DownloadStatus
import com.suhel.llamabro.demo.models.FitView
import com.suhel.llamabro.demo.models.Fits
import com.suhel.llamabro.demo.models.HubSearch
import com.suhel.llamabro.demo.models.LibraryModel
import com.suhel.llamabro.demo.models.ModelLibrary
import com.suhel.llamabro.demo.models.RepoFile
import com.suhel.llamabro.demo.models.SizeTier
import com.suhel.llamabro.demo.models.Sizes
import com.suhel.llamabro.demo.runtime.Limits
import com.suhel.llamabro.hub.HfModel
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import java.util.concurrent.ConcurrentHashMap
import kotlin.coroutines.CoroutineContext

/**
 * A Models page row's own flows: its fit ([fit]), its size ([size]) and what its repo is doing here ([state]), so
 * either changing recomposes that row alone. Each lives in the scope its caller passes, the row's own in the page
 * (`rememberCoroutineScope`), so a row that scrolled away takes its flows with it. What a row's flows learned that
 * isn't read at once (an exact size from the stored files, the download ahead in the queue) is kept until the next
 * search ([forget]), so a row that scrolls back starts from it rather than flickering from the guess.
 */
@OptIn(ExperimentalCoroutinesApi::class)
internal class RowStates(
    private val hub: HubSearch,
    private val models: ModelLibrary,
    private val deviceFacts: StateFlow<DeviceFacts?>,
    private val library: StateFlow<List<LibraryModel>?>,
    private val downloading: StateFlow<List<HfModel>?>,
    /** Where the stored files are read and decoded. */
    private val io: CoroutineContext,
) {
    // external event: the card reports the fit it measured
    private val exactFits = MutableStateFlow<Map<String, FitView>>(emptyMap())

    // the last exact size per repo, and the name of the download ahead per queued model, as rows' flows found them
    private val lastSizes = ConcurrentHashMap<String, SizeText>()
    private val lastAhead = ConcurrentHashMap<HfModel, String>()

    /** A new search: what rows learned for the last one is let go, so it never grows with the searches made. */
    fun forget() {
        lastSizes.clear()
        lastAhead.clear()
    }

    /**
     * How [row] runs here, with no call of its own: a catalog model from the sizes it ships, any other guessed from
     * the Hub's facts the search brought (F175). A row with no size of its own (no parameter count, or one its name
     * contradicts) has none until the card has cached the repo's files, and then theirs. An [exactFit] replaces a
     * guess. Kept per file ([fileOf]), never per model: a suggestion, its download in another quant and the file on
     * the phone each have their own fit. Eager in [scope], the row's own: its first frame draws the value already
     * known, and the flow ends with the row.
     */
    fun fit(row: ModelEntry, scope: CoroutineScope): StateFlow<FitView?> {
        val file = fileOf(row)
        val exact = exactFits.map { it[file] }.distinctUntilChanged()
        val sizes = if (row.size == null) size(row, scope) else MutableStateFlow(row.size)
        val fitOf = { phone: DeviceFacts?, known: FitView?, size: SizeText? ->
            known ?: phone?.let { guess(row, size, it) }
        }
        return combine(deviceFacts, exact, sizes, fitOf)
            .stateIn(scope, SharingStarted.Eagerly, fitOf(deviceFacts.value, exactFits.value[file], sizes.value))
    }

    /**
     * [row]'s size on its line: its own (the catalog's, the file on the phone, a download's record), and for a row
     * whose size is only guessed, the exact size once the card has cached the repo's files: the Recommended file the
     * card would offer, with its image reader (docs/design/models-page.md §7). One stored read per row, no request.
     */
    fun size(row: ModelEntry, scope: CoroutineScope): StateFlow<SizeText?> {
        val own = row.size
        return if (own is SizeText.Exact || row.key != null) {
            // a constant: a row's own size never changes
            MutableStateFlow(own).asStateFlow()
        } else {
            val repo = row.repo.lowercase()
            hub
                .files(row.repo)
                .map { cached -> cached.value?.let(::recommendedSize) ?: own }
                .flowOn(io)
                .distinctUntilChanged()
                .onEach { if (it is SizeText.Exact) lastSizes[repo] = it }
                .stateIn(scope, SharingStarted.Eagerly, lastSizes[repo] ?: own)
        }
    }

    /**
     * The card sized [row]'s files: the fit of the file it recommends stands over the guess of a row with no file of
     * its own (a Hub result, whose size is that file's); a row with a file already has its exact fit.
     */
    fun exactFit(row: ModelEntry, fit: FitView) {
        if (row.key == null && row.catalog == null) exactFits.update { it + (fileOf(row) to fit) }
    }

    /**
     * What [row]'s repo is doing here, from the repository alone, so a download started anywhere (another screen, an
     * earlier visit, the notification) shows: under way, waiting, paused or failed while any quant of it downloads,
     * with the ring panel's view, else on the phone when any quant is.
     */
    fun state(row: ModelEntry, scope: CoroutineScope): StateFlow<RowState?> {
        val where = { onPhone: List<LibraryModel>?, downloads: List<HfModel>? ->
            val downloading = downloads.orEmpty().firstOrNull { it.repo.equals(row.repo, ignoreCase = true) }
            when {
                downloading != null -> RowWhere.Downloading(downloading)
                onPhone.orEmpty().any { it.key.repo.equals(row.repo, ignoreCase = true) } -> RowWhere.OnPhone
                else -> RowWhere.Absent
            }
        }
        return combine(library, downloading) { onPhone, downloads -> where(onPhone, downloads) }
            .distinctUntilChanged()
            .flatMapLatest { here ->
                when (here) {
                    is RowWhere.Downloading -> downloadState(here.key)
                    RowWhere.OnPhone -> flowOf(RowState(RowBadge.OnPhone, null))
                    RowWhere.Absent -> flowOf(null)
                }
            }.distinctUntilChanged()
            .stateIn(
                scope,
                SharingStarted.Eagerly,
                firstState(row, where(library.value, downloading.value)),
            )
    }

    /**
     * The row's state as the first frame draws it, from what is already read: a download's row has its panel from the
     * first frame (§3, "heights never change within a mode"), its total from the row's own size, which is the record's.
     */
    private fun firstState(row: ModelEntry, here: RowWhere): RowState? =
        when (here) {
            is RowWhere.Downloading -> {
                val key = here.key
                val status = models.shownNow(key)
                val ahead = lastAhead[key].takeIf { status == DownloadStatus.Absent }
                val bytes = row.size?.bytes.takeIf { row.key == key }
                RowState(badgeOf(status), DownloadViews.of(key, status, bytes, ahead))
            }

            RowWhere.OnPhone -> {
                RowState(RowBadge.OnPhone, null)
            }

            RowWhere.Absent -> {
                null
            }
        }

    private fun downloadState(key: HfModel): Flow<RowState> =
        combine(models.shown(key), models.records.map { it[key] }.distinctUntilChanged()) { status, record ->
            status to record
        }.flatMapLatest { (status, record) ->
            val ahead = if (status == DownloadStatus.Absent) models.aheadOf(key) else flowOf(null)
            ahead.map { name ->
                if (name != null) lastAhead[key] = name else lastAhead.remove(key)
                RowState(badgeOf(status), DownloadViews.of(key, status, record?.totalBytes, name))
            }
        }
}

/**
 * How [row] runs on [phone] before the card measures it, by the one formula every row, the switcher and the card use
 * ([Fits.quick]: the whole size for memory, the model file for speed, D121): from its size, which is
 * the file on the phone's, the catalog's, a download's record or the guess from the Hub's facts (F175), or from the
 * [size] of the Recommended file in its cached listing.
 */
private fun guess(row: ModelEntry, size: SizeText?, phone: DeviceFacts): FitView? =
    size?.takeIf { it.bytes > 0 }?.let {
        Fits.quick(it.bytes, Fits.speedBytes(it.modelBytes, row.repo, row.parameters, row.activeParameters), phone)
    }

/** The file a row stands for, its fit's key: its own, the catalog's for a suggestion, else its repo's Recommended. */
internal fun fileOf(row: ModelEntry): String = ModelEntry.listKey(row)

private fun badgeOf(status: DownloadStatus): RowBadge =
    when (status) {
        DownloadStatus.Absent -> RowBadge.Queued
        is DownloadStatus.Downloading -> RowBadge.Downloading(status.fraction())
        is DownloadStatus.Partial -> RowBadge.Paused
        is DownloadStatus.Failed -> RowBadge.Failed(Limits.forDownload(status).line)
        DownloadStatus.Complete -> RowBadge.OnPhone
    }

private fun recommendedSize(files: List<RepoFile>): SizeText? =
    Sizes.tiers(files)[SizeTier.Recommended]?.let { SizeText.Exact(it.bytes + it.encoderBytes, it.bytes) }

/** Where a repo stands here: a quant of it downloading ([key]), else on the phone, else neither. */
private sealed interface RowWhere {
    data class Downloading(val key: HfModel) : RowWhere

    data object OnPhone : RowWhere

    data object Absent : RowWhere
}
