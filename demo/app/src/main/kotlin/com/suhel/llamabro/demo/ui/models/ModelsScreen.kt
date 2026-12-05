package com.suhel.llamabro.demo.ui.models

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.lazy.LazyItemScope
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.collapse
import androidx.compose.ui.semantics.expand
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.paging.compose.LazyPagingItems
import androidx.paging.compose.itemKey
import com.suhel.llamabro.demo.R
import com.suhel.llamabro.demo.data.settings.FiltersChange
import com.suhel.llamabro.demo.data.settings.SearchFilters
import com.suhel.llamabro.demo.data.settings.SizeFilter
import com.suhel.llamabro.demo.designsystem.components.AskInPlace
import com.suhel.llamabro.demo.designsystem.components.DemoIcons
import com.suhel.llamabro.demo.designsystem.components.GroupPlace
import com.suhel.llamabro.demo.designsystem.components.GroupRow
import com.suhel.llamabro.demo.designsystem.components.IconAction
import com.suhel.llamabro.demo.designsystem.components.IconActionStyle
import com.suhel.llamabro.demo.designsystem.components.LinkUnder
import com.suhel.llamabro.demo.designsystem.components.ListRow
import com.suhel.llamabro.demo.designsystem.components.Notice
import com.suhel.llamabro.demo.designsystem.components.PageIntro
import com.suhel.llamabro.demo.designsystem.components.RowFoldMark
import com.suhel.llamabro.demo.designsystem.components.RowQuestion
import com.suhel.llamabro.demo.designsystem.components.SearchField
import com.suhel.llamabro.demo.designsystem.components.SectionLabel
import com.suhel.llamabro.demo.designsystem.components.SectionNote
import com.suhel.llamabro.demo.designsystem.components.SwipeToRemove
import com.suhel.llamabro.demo.designsystem.components.TextAction
import com.suhel.llamabro.demo.designsystem.components.TopBar
import com.suhel.llamabro.demo.designsystem.effects.Unfold
import com.suhel.llamabro.demo.designsystem.effects.listItemMotion
import com.suhel.llamabro.demo.designsystem.foundation.DemoSpacing
import com.suhel.llamabro.demo.designsystem.layout.GapAbove
import com.suhel.llamabro.demo.designsystem.layout.LazyStack
import com.suhel.llamabro.demo.designsystem.layout.ListHomeScreen
import com.suhel.llamabro.demo.designsystem.patterns.chat.ChipRows
import com.suhel.llamabro.demo.designsystem.patterns.models.PickCard
import com.suhel.llamabro.demo.models.FitView
import com.suhel.llamabro.demo.models.Format
import com.suhel.llamabro.demo.text.UiText
import com.suhel.llamabro.demo.text.resolve
import com.suhel.llamabro.demo.text.uiText
import kotlinx.coroutines.flow.drop

/** The fresh install's one line over the field (docs/design/models-page.md §2), verbatim. */
private const val INTRO = "intro"

internal val MODELS_INTRO = uiText(R.string.models_intro)
internal const val MODELS_SEARCH = "models_search"

/** True with nothing on the phone, and with only the Library's embedder, which this page doesn't list. */
internal val NO_CHAT_MODELS = uiText(R.string.models_no_chat_models)
internal val NO_MATCHES = uiText(R.string.models_no_matches)
internal val SEARCH_FAILED = uiText(R.string.models_search_failed)
internal val OFFLINE_LINE = uiText(R.string.models_offline)
internal val MORE_FAILED = uiText(R.string.models_more_failed)
internal val NOTHING_FITS = uiText(R.string.models_nothing_fits)
internal const val MODELS_SETTINGS = "models_settings"
internal const val MODELS_FILTERS = "models_filters"

/** What the page draws, read from the view model's flows. */
@Immutable
data class ModelsPage(
    val browse: Browse?,
    val search: SearchView,
    val searching: Boolean,
    val fetching: Boolean,
    /** A remove or a cancel that didn't happen, said in one line the person can close. */
    val problem: Problem? = null,
    /** What a swipe's removal asks. */
    val removing: RemoveQuestion? = null,
    val cancelQuestion: CancelQuestion? = null,
    /** The fresh install's intro, known from the settings before the list is. */
    val intro: Boolean = browse?.intro == true,
    /** The search's filters (models-search design §5): the field's dot and the Hub label's line name changed ones. */
    val filters: SearchFilters = SearchFilters(),
)

/** What the page's controls do. */
@Immutable
class ModelsActions(
    val onQuery: (String) -> Unit = {},
    val onFocus: (Boolean) -> Unit = {},
    val onSubmit: () -> Unit = {},
    val onRecent: (String) -> Unit = {},
    val onLeaveSearch: () -> Unit = {},
    val onRetry: () -> Unit = {},
    val onRemove: (ModelEntry) -> Unit = {},
    val onConfirmRemove: () -> Unit = {},
    val onDismissRemove: () -> Unit = {},
    val onDismissProblem: () -> Unit = {},
    val onConfirmCancel: () -> Unit = {},
    val onKeepDownload: () -> Unit = {},
    /** The search's filters changed, from the sheet, the Hub label's Reset or a notice's "Any size"; saved. */
    val onFilters: (FiltersChange) -> Unit = {},
)

/** Draws one model's row; `fromHub` for a Hugging Face result, whose opening keeps the query. */
typealias RowSlot = @Composable (entry: ModelEntry, fromHub: Boolean, modifier: Modifier) -> Unit

/** Draws the pick's card. */
typealias PickSlot = @Composable (entry: ModelEntry, modifier: Modifier) -> Unit

/**
 * The page, stateless (docs/design/models-page.md §2): the top bar, the intro on a fresh install, the field, then one
 * list across both modes ([modelsItems]): browse's groups, or search's recent searches, the same groups narrowed to the
 * query and Hugging Face's rows. One list with stable keys, so a row in both modes stays put as the mode changes and
 * only what enters or leaves animates; rows move between groups as one item,
 * keyed by their file ([ModelEntry.listKey]). Back in search mode returns to browse. With no Back in the bar ([onBack]
 * null), search adds none, so clearing the field returns to browse too.
 */
@Composable
fun ModelsScreen(
    page: ModelsPage,
    actions: ModelsActions,
    onBack: (() -> Unit)?,
    modifier: Modifier = Modifier,
    /** Opens Settings, from the top bar; null where Settings has another way in. */
    onSettings: (() -> Unit)? = null,
    /** Hugging Face's rows, a page at a time; the search's answer says how many and what to say beside them. */
    hubRows: LazyPagingItems<ModelEntry> = rememberHubRows(emptyList()),
    /** Draws the pick's card. */
    pick: PickSlot = { _, _ -> },
    /** Draws the downloads' strip. */
    strip: @Composable (Modifier) -> Unit = {},
    /** The way to Downloads, in the top bar. */
    downloadsAction: @Composable () -> Unit = {},
    row: RowSlot,
) {
    val focus = LocalFocusManager.current
    val leaveSearch = {
        focus.clearFocus()
        actions.onLeaveSearch()
    }
    BackHandler(enabled = page.searching, onBack = leaveSearch)
    // asked after search's, so Back answers a question before it leaves search
    BackHandler(enabled = page.removing != null, onBack = actions.onDismissRemove)
    BackHandler(enabled = page.cancelQuestion != null, onBack = actions.onKeepDownload)
    var explaining by rememberSaveable { mutableStateOf(false) }
    var filtering by rememberSaveable { mutableStateOf(false) }
    var tooBigOpen by rememberSaveable { mutableStateOf(false) }
    ListHomeScreen(
        topBar = {
            TopBar(
                stringResource(R.string.common_models),
                onBack = onBack?.let { if (page.searching) leaveSearch else it },
                end = {
                    downloadsAction()
                    onSettings?.let {
                        IconAction(
                            DemoIcons.Settings,
                            stringResource(R.string.common_settings),
                            it,
                            Modifier.testTag(MODELS_SETTINGS),
                        )
                    }
                },
            )
        },
        // the field floats with the bar and the list scrolls on under both (D148)
        header = {
            SearchField(
                page.search.query,
                actions.onQuery,
                // the field filters your own models first; where the extra rows come from, their label says
                stringResource(R.string.models_search_hint),
                Modifier
                    .fillMaxWidth()
                    .testTag(MODELS_SEARCH)
                    .onFocusChanged { actions.onFocus(it.hasFocus) },
                onSearch = actions.onSubmit,
                onClear = if (onBack == null) leaveSearch else ({ actions.onQuery("") }),
                loading = page.fetching,
                // the search's filters, one tap away; a dot while any isn't at its default (models-search design §5)
                trailing = {
                    IconAction(
                        DemoIcons.Filter,
                        stringResource(R.string.models_search_filters),
                        { filtering = true },
                        Modifier.testTag(MODELS_FILTERS),
                        style = IconActionStyle.Muted,
                        // what a screen reader hears while the dot shows: some filter isn't at its default
                        mark = stringResource(R.string.models_filters_changed).takeIf { !page.filters.isDefault },
                    )
                },
            )
            // a remove or a cancel that didn't happen: one plain line under the field, its failure word in danger,
            // closed by its own action, never a row's card in the list
            Unfold(page.problem) { problem ->
                Notice(
                    problem.text.resolve(),
                    Modifier.testTag("models_problem"),
                    lead = problem.lead.resolve(),
                    onClose = actions.onDismissProblem,
                )
            }
        },
        modifier = modifier.testTag("models"),
        gutter = true,
    ) { bars ->
        // the intro is browse's (§2): the list's first item, so it scrolls away with the rows; it goes as search mode
        // starts and comes back with Back
        val intro = page.intro && !page.searching
        val items = modelsItems(page, tooBigOpen)
        val slots = ModelsSlots(row, pick, strip, { questionOf(it, page, actions) }) { tooBigOpen = it }
        ModelsList(items, hubRows, page.searching, actions, slots, bars, intro) { explaining = true }
    }
    if (filtering) FilterSheet(page.filters, actions.onFilters, onDismiss = { filtering = false })
    if (explaining) WhatsAModelDialog(onDismiss = { explaining = false })
}

/** What [entry]'s row asks: to remove the model that was swiped, or to cancel or remove its download. */
@Composable
private fun questionOf(entry: ModelEntry, page: ModelsPage, actions: ModelsActions): RowQuestion? {
    val removing = page.removing?.takeIf { entry.onPhone && it.model.key == entry.key }
    if (removing != null) {
        val confirm = TextAction(removing.confirmLabel.resolve(), actions.onConfirmRemove)
        return RowQuestion(removing.title.resolve(), confirm, actions.onDismissRemove, removing.text.resolve())
    }
    return page.cancelQuestion
        ?.takeIf { it.row == ModelEntry.listKey(entry) && !entry.onPhone }
        ?.asked(actions.onConfirmCancel, actions.onKeepDownload)
}

/**
 * The page's one list: every item enters, leaves and moves with [listItemMotion]. Hugging Face's rows are drawn where
 * [ModelsItem.HubRows] stands, one lazy item each, keyed by the model's group (unique in a search's stored rows).
 */
@Composable
private fun ModelsList(
    items: List<ModelsItem>,
    hubRows: LazyPagingItems<ModelEntry>,
    searching: Boolean,
    actions: ModelsActions,
    slots: ModelsSlots,
    bars: PaddingValues,
    intro: Boolean,
    onWhatsAModel: () -> Unit,
) {
    val state = rememberLazyListState()
    // a mode change starts the list at its top: the lazy list keeps its first visible item by key, so leaving search
    // came back scrolled by the recent searches' height, the On this phone label under the field. The change is read
    // from the mode itself (its first value, as after a rotation, moves nothing), and asked before the next layout
    // pass, so the frame that lays the new items out lays them from the top
    val mode by rememberUpdatedState(searching)
    LaunchedEffect(state) { snapshotFlow { mode }.drop(1).collect { state.requestScrollToItem(0) } }
    // no gap of the list's own: the rows of a list join into its card, and every other item brings the gap over it
    LazyStack(DemoSpacing.none, Modifier.fillMaxSize().testTag("model_list"), state = state, padding = bars) {
        if (intro) {
            item(key = INTRO, contentType = INTRO) {
                Column(Modifier.listItemMotion(this)) {
                    GapAbove(DemoSpacing.item)
                    PageIntro(MODELS_INTRO.resolve())
                    LinkUnder(TextAction(stringResource(R.string.models_whats_a_model), onWhatsAModel), inset = false)
                }
            }
        }
        items.forEachIndexed { index, entry ->
            val before = items.getOrNull(index - 1)
            val gap = if (before == null && !intro) firstGap(entry) else gapBetween(before, entry)
            when (entry) {
                ModelsItem.HubRows -> {
                    items(
                        hubRows.itemCount,
                        key = hubRows.itemKey { "hub:${it.groupKey}" },
                        contentType = { ModelsItem.Row::class },
                    ) { row ->
                        // placeholders are off, so a loaded index always has its row
                        hubRows[row]?.let {
                            val place = GroupPlace.of(row, hubRows.itemCount)
                            val over = if (row == 0) gap else DemoSpacing.none
                            RowItem(it, actions, slots.row, slots.question(it), place, over, true)
                        }
                    }
                }

                is ModelsItem.Single -> {
                    val place = GroupPlace.of(!joins(before, entry), !joins(entry, items.getOrNull(index + 1)))
                    item(key = entry.key, contentType = entry::class) {
                        ListItem(entry, actions, slots, place, gap, hubRows::retry)
                    }
                }
            }
        }
    }
}

/** Whether [item] is the next row of the list [before] is in. */
private fun joins(before: ModelsItem?, item: ModelsItem?): Boolean =
    item is ModelsItem.Row && (before is ModelsItem.Row || (before as? ModelsItem.TooBig)?.open == true)

/** The gap over the page's first item: a label keeps clear of the field. */
private fun firstGap(item: ModelsItem): Dp = if (item is ModelsItem.Label) DemoSpacing.item else DemoSpacing.none

/** The gap between two items: none in a list, a label's over what it names, and a section's between sections. */
private fun gapBetween(before: ModelsItem?, item: ModelsItem): Dp =
    when {
        joins(before, item) -> DemoSpacing.none
        before is ModelsItem.Label || before is ModelsItem.Filters -> DemoSpacing.block
        item is ModelsItem.Label || item is ModelsItem.TooBig -> DemoSpacing.section
        else -> DemoSpacing.compact
    }

/** What draws the list's models, and what opens or closes the too big ones. */
private class ModelsSlots(
    val row: RowSlot,
    val pick: PickSlot,
    val strip: @Composable (Modifier) -> Unit,
    /** What a row asks in its place, if it does. */
    val question: @Composable (ModelEntry) -> RowQuestion?,
    val onTooBig: (Boolean) -> Unit,
)

/** The fold over the models too big for this phone, its list's first row; a screen reader hears whether it is open. */
@Composable
private fun TooBigFold(item: ModelsItem.TooBig, place: GroupPlace, onOpen: (Boolean) -> Unit) {
    GroupRow(place) {
        ListRow(
            stringResource(R.string.models_too_big_count, item.count),
            onClick = { onOpen(!item.open) },
            modifier =
                Modifier.testTag(MODELS_TOO_BIG).semantics {
                    val turn = {
                        onOpen(!item.open)
                        true
                    }
                    if (item.open) collapse(action = turn) else expand(action = turn)
                },
            control = { RowFoldMark(item.open) },
        )
    }
}

/** One item of the list other than Hugging Face's paged rows, with the [gap] over it and its [place] in its list. */
@Composable
private fun LazyItemScope.ListItem(
    item: ModelsItem.Single,
    actions: ModelsActions,
    slots: ModelsSlots,
    place: GroupPlace,
    gap: Dp,
    onMore: () -> Unit,
) {
    if (item is ModelsItem.Row) {
        RowItem(item.entry, actions, slots.row, slots.question(item.entry), place, gap, item.fromHub)
        return
    }
    Column(Modifier.listItemMotion(this, label = item is ModelsItem.Label)) {
        GapAbove(gap)
        when (item) {
            is ModelsItem.Searches -> {
                ChipRows(item.queries, actions.onRecent, Modifier.testTag("model_searches"))
            }

            is ModelsItem.Label -> {
                SectionLabel(item.text.resolve(), note = item.note?.resolve())
            }

            is ModelsItem.Line -> {
                PlainLine(item, actions, onMore)
            }

            is ModelsItem.Filters -> {
                SectionNote(
                    item.text.resolve(),
                    Modifier.testTag(HUB_FILTERS),
                    action =
                        TextAction(
                            stringResource(R.string.common_reset),
                        ) { actions.onFilters { SearchFilters() } },
                )
            }

            is ModelsItem.Pick -> {
                slots.pick(item.entry, Modifier)
            }

            ModelsItem.Strip -> {
                slots.strip(Modifier)
            }

            is ModelsItem.TooBig -> {
                TooBigFold(item, place, slots.onTooBig)
            }

            // drawn above, with its swipe
            is ModelsItem.Row -> {
                Unit
            }
        }
    }
}

/** A plain line where content would be, with its action. */
@Composable
private fun PlainLine(item: ModelsItem.Line, actions: ModelsActions, onMore: () -> Unit) {
    Notice(
        item.text.resolve(),
        if (item.key == HUB_NOTICE || item.key == HUB_MORE) Modifier.testTag(item.key) else Modifier,
        action =
            item.action?.let { label ->
                TextAction(
                    label.resolve(),
                    when (item.does) {
                        LineAction.Retry -> actions.onRetry
                        LineAction.More -> onMore
                        LineAction.AnySize -> ({ actions.onFilters { it.copy(size = SizeFilter.Any) } })
                        LineAction.None -> ({})
                    },
                )
            },
    )
}

internal val DOWNLOADING = uiText(R.string.common_downloading)
internal val ON_THIS_PHONE = uiText(R.string.common_on_this_phone)

internal val PICK = uiText(R.string.models_pick)
internal val OR_PICK = uiText(R.string.models_or_pick)
internal val ADD_ONE = uiText(R.string.models_add_one)
internal const val MODELS_PICK = "models_pick"
internal const val MODELS_TOO_BIG = "models_too_big"

/** Search's catalog matches, whatever their fit here. */
internal val FROM_CATALOG = uiText(R.string.models_from_catalog)
internal val HAVE_EVERY = uiText(R.string.models_have_every)
internal val FROM_HUB = uiText(R.string.models_from_hub)
internal const val HUB_NOTICE = "hub_notice"
internal const val HUB_MORE = "hub_more"
internal const val HUB_FILTERS = "hub_filters"

/** What the models take and what is left, the On this phone section's note: "6.1 GB · 120 GB free". */
internal fun storageNote(storage: StorageInfo): UiText =
    Format.dottedText(
        Format.storageText(storage.usedBytes),
        uiText(R.string.models_free, Format.storageText(storage.freeBytes)),
    )

/** On a phone where no catalog model runs well: one line naming the smallest, never a kneeling pick (§2). */
internal fun shortOnMemoryLine(smallest: ModelEntry): UiText =
    smallest.size?.let { uiText(R.string.models_short_on_memory_sized, smallest.name, it.text()) }
        ?: uiText(R.string.models_short_on_memory, smallest.name)

/**
 * A model's row: its part of its list's card, which swipes to be removed while it is on the phone and asks nothing, and
 * asks in its own place. It takes its own [question] and not the page's, so a page that changes redraws only the row
 * that asks.
 */
@Composable
@Suppress("LongParameterList") // the row's own, one parameter each, so that it can be skipped
private fun LazyItemScope.RowItem(
    entry: ModelEntry,
    actions: ModelsActions,
    row: RowSlot,
    question: RowQuestion?,
    place: GroupPlace,
    gap: Dp,
    fromHub: Boolean,
) {
    // one call site for every row: a suggestion, its download and the model it lands as are the same composition, so
    // Get moves the same row, and a landing folds the footer away and fades "Default" in rather than redrawing it
    // only a model on the phone swipes to remove
    val tag =
        when {
            entry.onPhone -> Modifier.testTag("library_model")
            entry.key != null -> Modifier.testTag("download_row")
            else -> Modifier
        }
    Column(Modifier.listItemMotion(this)) {
        GapAbove(gap)
        SwipeToRemove(
            stringResource(R.string.common_remove),
            { actions.onRemove(entry) },
            tag,
            enabled = entry.onPhone && question == null,
            place = place,
        ) {
            GroupRow(place) {
                AskInPlace(question) { row(entry, fromHub && !entry.onPhone, Modifier) }
            }
        }
    }
}

/** [entry] as the pick's card. */
@Composable
internal fun EntryPick(
    entry: ModelEntry,
    fit: FitView?,
    onGet: () -> Unit,
    onOpen: () -> Unit,
    modifier: Modifier = Modifier,
) = PickCard(
    entry.name,
    entry.catalog
        ?.purpose
        ?.resolve()
        .orEmpty(),
    entry.size?.let { Format.dottedText(it.text(), Format.downloadTimeText(it.bytes)).resolve() }.orEmpty(),
    fit?.label?.level(),
    fit
        ?.label
        ?.text()
        ?.resolve()
        .orEmpty(),
    stringResource(R.string.models_download),
    onGet,
    onOpen,
    modifier.testTag(MODELS_PICK),
)
