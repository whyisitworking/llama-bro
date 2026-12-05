package com.suhel.llamabro.demo.ui.models

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.suhel.llamabro.demo.R
import com.suhel.llamabro.demo.models.Cached
import com.suhel.llamabro.demo.models.DeviceFacts
import com.suhel.llamabro.demo.models.DownloadRecord
import com.suhel.llamabro.demo.models.DownloadStatus
import com.suhel.llamabro.demo.models.FitView
import com.suhel.llamabro.demo.models.HubCard
import com.suhel.llamabro.demo.models.HubLinks
import com.suhel.llamabro.demo.models.LibraryModel
import com.suhel.llamabro.demo.models.LinkTarget
import com.suhel.llamabro.demo.models.ModelLibrary
import com.suhel.llamabro.demo.models.ModelRemover
import com.suhel.llamabro.demo.models.SizeTier
import com.suhel.llamabro.demo.models.Sizes
import com.suhel.llamabro.demo.runtime.OrderedWrites
import com.suhel.llamabro.demo.text.uiText
import com.suhel.llamabro.hub.HfModel
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.runningReduce
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlin.coroutines.CoroutineContext

/**
 * A model's card (docs/design/models-page.md §4). Everything shown is [view], one `combine` of local flows: the
 * library and the queue, the download's state and record, and the Hub's cached files, page and facts; the person's
 * inputs are the quant picked and "Another size". [view] is null until each of those local reads has
 * answered once (Room only, never the network), so the card's first drawn frame is final from the cache; the reserved
 * shapes (three blank sizes, the maker's line) show only when the cache truly holds nothing (D118). It asks the Hub
 * to refresh the files, the page and the facts once. [CardViews] derives the view. [onExactFit] hears the Recommended
 * file's fit once: the list's guess gives way to it.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class ModelSheetViewModel(
    val row: ModelEntry,
    private val hub: HubCard,
    private val models: ModelLibrary,
    private val facts: suspend () -> DeviceFacts,
    private val onExactFit: (FitView) -> Unit = {},
    /** The size the card starts on instead of Recommended ("Smaller size", from a chat on this model). */
    startTier: SizeTier? = null,
    /** Where a page is parsed: off the main thread. */
    private val work: CoroutineContext = Dispatchers.Default,
    /** Whether Get asks for the notification permission first (the phone tests turn it off). */
    val asksForNotifications: Boolean = true,
    /** What a link on the page opens: a model's card or the browser (`ModelDiscovery.related`, D156). */
    private val related: suspend (String) -> LinkTarget = { LinkTarget.Browser(it) },
    /** Removes a model, in the app's scope; removing the one server mode serves asks to stop serving first. */
    private val remover: ModelRemover = ModelRemover(models),
    /** "Use for new chats" on a model's key as text, as the switcher's. */
    private val pinDefault: suspend (String) -> Unit = {},
    /** Runs "Use for new chats", which must finish though the card closes. */
    background: CoroutineScope,
) : ViewModel() {
    /** "Use for new chats", in the order it was tapped (F228). */
    private val writes = OrderedWrites(background)

    private val repo = row.repo.lowercase()
    private val cards = CardViews(row, startTier)

    // user input: Basic or Advanced

    // user input: the quant picked
    private val pickInput = MutableStateFlow<String?>(null)

    // a card opened on a size (from a chat on this very model) is there to get another one
    // user input: "Another size" opened, Done closed it
    private val choosingInput = MutableStateFlow(startTier != null)

    // an action's outcome: a cancel that failed, closed by the person
    private val problemInput = MutableStateFlow<Problem?>(null)

    // user input: the Cancel question asked about one download, answered by Keep or Cancel download
    private val askingInput = MutableStateFlow<CancelQuestion?>(null)

    // an action's progress: the repo a tapped link names, while the Hub is asked what it opens
    private val openingInput = MutableStateFlow<String?>(null)

    // a link's answer, acted on once by the route: a card pushed or the browser opened, after a rotation too
    private val openedTargets = Channel<LinkTarget>(Channel.BUFFERED)
    private var lookup: Job? = null
    private var taps = 0

    // the card is sliding away (a link's card or Back): it takes no more taps and opens nothing more
    private var leaving = false

    /**
     * This repo here. The download followed is the row's own file when it is queued (two quants of one repo may be),
     * else the repo's first.
     */
    private val here: Flow<RepoHere> =
        combine(models.library, models.downloading) { onPhone, downloads ->
            val installed = onPhone.filter { it.key.repo.lowercase() == repo }
            RepoHere(
                downloading =
                    downloads.firstOrNull { it == row.key } ?: downloads.firstOrNull { it.repo.lowercase() == repo },
                onPhone = installed.firstOrNull { it.key == row.key } ?: installed.firstOrNull(),
                quants = installed.mapNotNull { it.key.tag?.uppercase() }.toSet(),
                installed = installed,
            )
        }.distinctUntilChanged()

    private val download: Flow<RepoDownload?> =
        here
            .map { it.downloading }
            .distinctUntilChanged()
            .flatMapLatest { key -> if (key == null) flowOf(null) else downloadOf(key) }

    // eagerly: the reads start with the card, before anything collects [view], which waits for them all
    private val local: StateFlow<CardInputs?> =
        combine(here, download, hub.files(repo), hub.page(repo), hub.repoFacts(repo), ::CardInputs)
            .stateIn(viewModelScope, SharingStarted.Eagerly, null)

    /**
     * The page, parsed apart from the other inputs and off the main thread, so a long README never holds them up;
     * parsed again only when what is stored or its failure changes, not while a refresh merely runs.
     */
    private val pageView: Flow<PageView> =
        hub
            .page(repo)
            .map { Cached(it.value, false, it.failure.takeIf { _ -> !it.refreshing }) }
            .distinctUntilChanged()
            .map(cards::page)
            .flowOn(work)

    /**
     * The phone's facts: local, read once the app starts, so the card waits for them rather than drawing its fit line
     * blank and filling it a moment later.
     */
    private val device: Flow<DeviceFacts?> = flow<DeviceFacts?> { emit(facts()) }

    private val choices: Flow<CardChoices> = combine(pickInput, choosingInput, device, ::CardChoices)

    /** The card, null until every local read has answered once; the route shows the sheet from then on. */
    val view: StateFlow<CardView?> =
        combine(local.filterNotNull(), pageView, choices, cards::of)
            // a maker's line held once the card is drawn stays: its going would move everything under it
            .runningReduce { shown, next ->
                if (shown.header.makerReserved && next.header.maker == null) {
                    next.copy(header = next.header.copy(makerReserved = true))
                } else {
                    next
                }
            }.distinctUntilChanged()
            .stateIn(viewModelScope, SharingStarted.Eagerly, null)

    /**
     * A cancel that couldn't stop the download's work, or a removal of this card's model that failed: this line says
     * so. Closed with its ✕, which shows the other if both failed.
     */
    val problem: StateFlow<Problem?> =
        combine(problemInput, remover.failed) { cancel, removal ->
            cancel ?: removal?.takeIf { it.key.repo.equals(row.repo, ignoreCase = true) }?.couldntRemove()
        }.stateIn(viewModelScope, SharingStarted.Eagerly, null)

    /** The repo a tapped link names while its card is looked up, for the notice "Opening <repo>…"; else null. */
    val opening: StateFlow<String?> = openingInput.asStateFlow()

    /** Where each tapped link goes, once: the latest tap's alone, an earlier lookup still running being cancelled. */
    val opened: Flow<LinkTarget> = openedTargets.receiveAsFlow()

    private val removal =
        ModelRemoval(remover, viewModelScope) {
            local.value
                ?.here
                ?.installed
                .orEmpty()
        }

    /**
     * The question Remove asks. It is forgotten once the foot no longer offers to remove the very file it names, so it
     * doesn't come back with that file.
     */
    val removing: StateFlow<RemoveQuestion?> = removal.question

    /** The question a Cancel asks ("0.9 GB has arrived. Cancelling deletes it."). */
    val asking: StateFlow<CancelQuestion?> = askingInput.asStateFlow()

    init {
        // asked in the foot, so it goes with the download it is about
        viewModelScope.launch {
            combine(askingInput.filterNotNull(), local) { asked, now -> asked to now?.download?.key }
                .collect { (asked, key) -> if (key != asked.key) askingInput.compareAndSet(asked, null) }
        }
        viewModelScope.launch {
            combine(removal.question.filterNotNull(), view) { asked, shown -> asked.model.key to shown?.foot }
                .collect { (asked, foot) -> if ((foot as? CardFoot.OnPhone)?.model?.key != asked) removal.dismiss() }
        }
        viewModelScope.launch { hub.refreshFiles(row.repo) }
        viewModelScope.launch { hub.refreshPage(row.repo) }
        viewModelScope.launch { hub.refreshRepoFacts(row.repo) }
        // the Recommended file's fit, once it is known, stands over the guess the list showed
        viewModelScope.launch {
            val exact =
                combine(local.filterNotNull(), device) { local, device ->
                    val recommended =
                        local.files.value
                            ?.let(Sizes::tiers)
                            ?.get(SizeTier.Recommended)
                    if (recommended == null || device == null) null else cards.fit(recommended, device)
                }.filterNotNull().first()
            onExactFit(exact)
        }
    }

    fun select(quant: String) {
        pickInput.value = quant
    }

    /** The card's one Try again: asks again for each of the files, page and facts that failed. */
    fun retry() {
        val now = local.value ?: return
        if (now.files.failure != null) viewModelScope.launch { hub.refreshFiles(row.repo) }
        if (now.page.failure != null) viewModelScope.launch { hub.refreshPage(row.repo) }
        if (now.facts.failure != null) viewModelScope.launch { hub.refreshRepoFacts(row.repo) }
    }

    fun getAnotherSize() {
        choosingInput.value = true
    }

    /** "Done" in the choice "Another size" opened: back to the foot's "Start a chat". */
    fun doneChoosing() {
        choosingInput.value = false
    }

    /** New chats use the model on the phone from now on. */
    fun useForNewChats() {
        val key = shownOnPhone()?.key ?: return
        writes.launch { pinDefault(key.toString()) }
    }

    /** Asks to remove the file the foot stands for ([removing]). */
    fun askRemove() {
        shownOnPhone()?.let(removal::ask)
    }

    fun confirmRemove() = removal.confirm()

    fun keepModel() = removal.dismiss()

    private fun shownOnPhone(): LibraryModel? = (view.value?.foot as? CardFoot.OnPhone)?.model

    /**
     * Starts the download of the selected file, recording the name, maker, whole size and model file's size (the fit's
     * speed) it was chosen with; returns
     * its key, or null when the foot offers no Get.
     */
    fun get(): HfModel? {
        val now = view.value ?: return null
        val foot = now.foot
        if (foot !is CardFoot.Get || !foot.enabled) return null
        val target = cards.target(checkNotNull(local.value), now.choice) ?: return null
        val key = HfModel.parse("${row.repo}:${target.quant}")
        models.get(key, DownloadRecord(key, row.name, now.header.maker, target.bytes, target.modelBytes))
        return key
    }

    /** The file of this repo on the phone that "Start a chat" opens; null when none is. */
    fun onPhone(): HfModel? =
        local.value
            ?.here
            ?.onPhone
            ?.key
            ?: local.value
                ?.download
                ?.takeIf { it.status == DownloadStatus.Complete }
                ?.key

    /** The ring's control: pauses a download, resumes a paused one, tries a stopped one again. */
    fun toggle() {
        val download = local.value?.download ?: return
        when (download.status) {
            is DownloadStatus.Downloading -> models.pause(download.key)
            is DownloadStatus.Partial, is DownloadStatus.Failed -> models.get(download.key)
            DownloadStatus.Absent, DownloadStatus.Complete -> Unit
        }
    }

    /** Cancels the download, or asks first ([asking]). */
    fun cancel() {
        val download = local.value?.download ?: return
        val status = download.status
        val total = download.record?.totalBytes ?: row.size?.bytes
        val question = DownloadViews.question(download.key, status, total, status is DownloadStatus.Failed)
        if (question != null) {
            askingInput.value = question
            return
        }
        cancelNow(download.key)
    }

    /**
     * Cancels the download the question named, by its key: if that one has since landed or gone while it was
     * asked, there is nothing to cancel, even when another quant of the repo has started.
     */
    fun confirmCancel() {
        val asked = askingInput.value ?: return
        askingInput.value = null
        when (models.state(asked.key).value) {
            is DownloadStatus.Downloading, is DownloadStatus.Partial, is DownloadStatus.Failed -> cancelNow(asked.key)
            DownloadStatus.Absent, DownloadStatus.Complete -> Unit
        }
    }

    fun keepDownload() {
        askingInput.value = null
    }

    fun dismissProblem() {
        if (problemInput.value != null) problemInput.value = null else remover.dismissFailure()
    }

    /**
     * A link on the page was tapped: asks what [url] opens ([opened]). A newer tap cancels the older lookup, so a slow
     * answer never lands over the card the person asked for since.
     */
    fun openLink(url: String) {
        if (leaving) return
        lookup?.cancel()
        val tap = ++taps
        openingInput.value = HubLinks.repoOf(url)
        lookup =
            viewModelScope.launch {
                try {
                    val target = related(url).awayFromHere(url)
                    if (!leaving) openedTargets.send(target)
                } finally {
                    // a cancelled lookup leaves the notice to the tap that replaced it
                    if (tap == taps) openingInput.value = null
                }
            }
    }

    // a link that opens this very card (its original, say) would push it again: its page goes to the browser instead
    private fun LinkTarget.awayFromHere(url: String): LinkTarget =
        if (this is LinkTarget.Card && model.repo.lowercase() == repo) LinkTarget.Browser(url) else this

    /**
     * The card started to slide away for a link's card or Back: the lookup still running is cancelled and an answer not
     * yet acted on is dropped, so nothing opens later, when the person comes back to this card; taps are ignored until
     * [stay].
     */
    fun leave() {
        leaving = true
        lookup?.cancel()
        lookup = null
        openingInput.value = null
        while (openedTargets.tryReceive().isSuccess) Unit
    }

    /** The slide away was caught and the card is shown again, or it is shown again by Back: its links work again. */
    fun stay() {
        leaving = false
    }

    private fun cancelNow(key: HfModel) {
        val cancelled = models.cancel(key)
        viewModelScope.launch {
            if (!cancelled.await()) {
                problemInput.value =
                    Problem(
                        uiText(R.string.models_could_not_cancel, row.name),
                        uiText(R.string.common_try_again_sentence),
                    )
            }
        }
    }

    private fun downloadOf(key: HfModel): Flow<RepoDownload> =
        combine(models.shown(key), models.records.map { it[key] }.distinctUntilChanged()) { status, record ->
            status to record
        }.flatMapLatest { (status, record) ->
            val ahead = if (status == DownloadStatus.Absent) models.aheadOf(key) else flowOf(null)
            ahead.map { RepoDownload(key, status, record, it) }
        }
}
