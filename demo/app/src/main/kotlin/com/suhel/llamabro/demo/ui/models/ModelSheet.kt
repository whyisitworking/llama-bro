package com.suhel.llamabro.demo.ui.models

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.UriHandler
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.suhel.llamabro.demo.designsystem.components.BackAction
import com.suhel.llamabro.demo.designsystem.components.ConfirmInPlace
import com.suhel.llamabro.demo.designsystem.components.DemoDialog
import com.suhel.llamabro.demo.designsystem.components.DemoIcons
import com.suhel.llamabro.demo.designsystem.components.DemoSheet
import com.suhel.llamabro.demo.designsystem.components.DemoSheetState
import com.suhel.llamabro.demo.designsystem.components.IconAction
import com.suhel.llamabro.demo.designsystem.components.IconActionStyle
import com.suhel.llamabro.demo.designsystem.components.ListRow
import com.suhel.llamabro.demo.designsystem.components.ListRowTitle
import com.suhel.llamabro.demo.designsystem.components.Notice
import com.suhel.llamabro.demo.designsystem.components.PrimaryButton
import com.suhel.llamabro.demo.designsystem.components.QuietButton
import com.suhel.llamabro.demo.designsystem.components.QuietButtonStyle
import com.suhel.llamabro.demo.designsystem.components.RadioMark
import com.suhel.llamabro.demo.designsystem.components.RowCard
import com.suhel.llamabro.demo.designsystem.components.SegmentedButton
import com.suhel.llamabro.demo.designsystem.components.SheetHeader
import com.suhel.llamabro.demo.designsystem.components.SheetReveal
import com.suhel.llamabro.demo.designsystem.components.TextAction
import com.suhel.llamabro.demo.designsystem.components.rememberDemoSheetState
import com.suhel.llamabro.demo.designsystem.components.rememberSheetReveal
import com.suhel.llamabro.demo.designsystem.effects.FadeThrough
import com.suhel.llamabro.demo.designsystem.effects.Unfold
import com.suhel.llamabro.demo.designsystem.foundation.DemoMotion
import com.suhel.llamabro.demo.designsystem.foundation.DemoSize
import com.suhel.llamabro.demo.designsystem.foundation.DemoSpacing
import com.suhel.llamabro.demo.designsystem.foundation.DemoType
import com.suhel.llamabro.demo.designsystem.foundation.LocalDemoColors
import com.suhel.llamabro.demo.designsystem.foundation.animationsDisabled
import com.suhel.llamabro.demo.designsystem.layout.Inline
import com.suhel.llamabro.demo.designsystem.layout.ReserveTallest
import com.suhel.llamabro.demo.designsystem.layout.Stack
import com.suhel.llamabro.demo.designsystem.layout.isLargeText
import com.suhel.llamabro.demo.designsystem.patterns.chat.MarkdownText
import com.suhel.llamabro.demo.designsystem.patterns.models.AcrossGutter
import com.suhel.llamabro.demo.designsystem.patterns.models.DownloadPanel
import com.suhel.llamabro.demo.designsystem.patterns.models.DownloadStage
import com.suhel.llamabro.demo.designsystem.patterns.models.DownloadView
import com.suhel.llamabro.demo.designsystem.patterns.models.FitSymbol
import com.suhel.llamabro.demo.designsystem.patterns.models.ModelFactsLine
import com.suhel.llamabro.demo.designsystem.patterns.models.OnGutter
import com.suhel.llamabro.demo.designsystem.patterns.models.QuantHeader
import com.suhel.llamabro.demo.designsystem.patterns.models.QuantRow
import com.suhel.llamabro.demo.models.FitView
import com.suhel.llamabro.demo.models.Format
import com.suhel.llamabro.demo.models.LinkTarget
import com.suhel.llamabro.demo.models.SizeTier
import com.suhel.llamabro.demo.ui.Screens
import com.suhel.llamabro.demo.ui.copyToClipboard
import com.suhel.llamabro.hub.HfModel
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/**
 * One card of a [ModelCardStack]: the stateful end. Its view model lives in the store of its [place] in the stack,
 * cleared when the card is popped or the sheet closes, which stops its work, and kept across a rotation. Every action
 * that closes the card slides it down first (models audit S9): Get asks about notifications, starts the download and
 * closes; "Start a chat" opens a new chat on the model and closes; a null [onChatWith] (a card opened from a chat, on
 * the model it runs) offers none. Back, and a link on the page to another model, slide it down too before the next
 * card rises (D156); any other link, and "Open on Hugging Face" beside the name, open the browser. [onExactFit] hears
 * the Recommended file's measured fit once.
 */
@Composable
internal fun ModelSheetRoute(
    screens: Screens,
    row: ModelEntry,
    place: CardPlace,
    onStarted: (HfModel) -> Unit,
    onDismiss: () -> Unit,
    onChatWith: ((HfModel) -> Unit)?,
    onExactFit: (FitView) -> Unit = {},
    startTier: SizeTier? = null,
) {
    val viewModel =
        viewModel(viewModelStoreOwner = place.owner) {
            screens.modelSheetViewModel(row, onExactFit, startTier)
        }
    val view by viewModel.view.collectAsStateWithLifecycle()
    val problem by viewModel.problem.collectAsStateWithLifecycle()
    val asking by viewModel.asking.collectAsStateWithLifecycle()
    val opening by viewModel.opening.collectAsStateWithLifecycle()
    val removing by viewModel.removing.collectAsStateWithLifecycle()
    val sheet = rememberDemoSheetState()
    val scope = rememberCoroutineScope()
    val closer = remember(sheet, scope) { CardCloser(sheet, scope) }
    val close = { then: () -> Unit -> closer.close(view, then = then) }
    // a close that moves to another card: the card stops taking links until it is shown again (only the latest tap
    // acts, and nothing stays queued for when Back returns here)
    val leave = { then: () -> Unit ->
        viewModel.leave()
        closer.close(view, onCaught = viewModel::stay, then = then)
    }
    // shown (again, after Back from a card over it): its links work
    LaunchedEffect(viewModel) { viewModel.stay() }
    val get =
        rememberAskNotificationsThen(viewModel.asksForNotifications) {
            viewModel.get()?.let(onStarted)
            close(onDismiss)
        }
    val uri = LocalUriHandler.current
    val related by rememberUpdatedState(place.onRelated)
    LaunchedEffect(viewModel) {
        viewModel.opened.collect { target ->
            when (target) {
                // a link to this very card arrives as the browser (ModelSheetViewModel.openLink)
                is LinkTarget.Card -> {
                    val entry = ModelEntry.of(target.model)
                    leave { related(entry) }
                }

                is LinkTarget.Browser -> {
                    openOutside(uri, target.url)
                }
            }
        }
    }
    val actions =
        remember(viewModel, get, onChatWith, onDismiss, place, uri) {
            CardActions(
                onMode = viewModel::setMode,
                onSelect = viewModel::select,
                onGet = get,
                onRetry = viewModel::retry,
                onToggle = viewModel::toggle,
                onCancel = { viewModel.cancel() },
                onConfirmCancel = viewModel::confirmCancel,
                onKeep = viewModel::keepDownload,
                onAnotherSize = viewModel::getAnotherSize,
                onDoneChoosing = viewModel::doneChoosing,
                onUseForNewChats = viewModel::useForNewChats,
                onRemove = viewModel::askRemove,
                onConfirmRemove = viewModel::confirmRemove,
                onKeepModel = viewModel::keepModel,
                onDismissProblem = viewModel::dismissProblem,
                onStartChat = {
                    viewModel.onPhone()?.let { key ->
                        close {
                            onChatWith?.invoke(key)
                            onDismiss()
                        }
                    }
                },
                onBack = place.onBack?.let { back -> { leave(back) } },
                onOpenInBrowser = { openOutside(uri, "$HUB_ORIGIN/${row.repo}") },
                onLink = viewModel::openLink,
            )
        }
    // the sheet opens once every local read has answered, so its first frame is final (D118)
    closer.shown(view)?.let {
        ModelCardSheet(
            it,
            actions,
            onDismiss,
            sheet,
            problem,
            asking,
            chatWith = onChatWith != null,
            opening = opening,
            removing = removing,
        )
    }
}

/** Opens [url] outside the app; a phone with nothing to open it leaves the tap without effect. */
private fun openOutside(uri: UriHandler, url: String) {
    try {
        uri.openUri(url)
    } catch (_: IllegalArgumentException) {
        Unit // no browser: the card stays as it was
    }
}

/**
 * Closes the card: while the sheet slides away it keeps the card it had, its Get foot and all (Get starts the download
 * at once, and the foot turning into the ring panel mid-slide read as the foot vanishing first). A drag that catches
 * the sheet on its way down keeps it open, and the card follows its view again.
 */
@Stable
internal class CardCloser(private val sheet: DemoSheetState, private val scope: CoroutineScope) {
    private var frozen by mutableStateOf<CardView?>(null)

    /** The card to draw: the one it had while it closes, else [live]. */
    fun shown(live: CardView?): CardView? = frozen ?: live

    // a close under way: a second (a tap during the slide) is ignored, so its action never runs after the first's
    private var closing = false

    /** Slides the sheet down, then [then]; [onCaught] if a drag catches it and it stays up. */
    fun close(now: CardView?, onCaught: () -> Unit = {}, then: () -> Unit) {
        if (closing) return
        closing = true
        frozen = now
        scope.launch {
            try {
                sheet.hideThenDismiss(then)
            } finally {
                closing = false
                // the hide was caught (or cancelled) and the sheet is still up: it is live again
                if (sheet.isVisible) {
                    frozen = null
                    onCaught()
                }
            }
        }
    }
}

/** What the card's controls do. */
@Immutable
class CardActions(
    val onMode: (SheetMode) -> Unit = {},
    val onSelect: (String) -> Unit = {},
    val onGet: () -> Unit = {},
    val onRetry: () -> Unit = {},
    val onToggle: () -> Unit = {},
    val onCancel: () -> Unit = {},
    val onConfirmCancel: () -> Unit = {},
    val onKeep: () -> Unit = {},
    val onAnotherSize: () -> Unit = {},
    val onDoneChoosing: () -> Unit = {},
    val onUseForNewChats: () -> Unit = {},
    /** Asks to remove the model on the phone, answered by [onConfirmRemove] or [onKeepModel]. */
    val onRemove: () -> Unit = {},
    val onConfirmRemove: () -> Unit = {},
    val onKeepModel: () -> Unit = {},
    val onDismissProblem: () -> Unit = {},
    val onStartChat: () -> Unit = {},
    /** Back to the card under this one; null on the root card, which has no Back. */
    val onBack: (() -> Unit)? = null,
    val onOpenInBrowser: () -> Unit = {},
    /** A link on the page was tapped. */
    val onLink: (String) -> Unit = {},
)

/**
 * The card, stateless (docs/design/models-page.md §4): the expandable sheet with the [view]'s parts in its one scroll
 * and its foot pinned under it. [problem] (a cancel that couldn't stop the work) sits under the
 * state line, and [opening] (the repo a tapped link names, while it is looked up) where it would; [asking] is the
 * question a Cancel past 300 MB asks, in a dialog whose confirm is in danger. On a card with [CardActions.onBack],
 * the system's Back goes back a card before it closes the sheet. While the foot asks to remove the model
 * ([removing]), Back keeps the model instead.
 */
@Composable
fun ModelCardSheet(
    view: CardView,
    actions: CardActions,
    onDismiss: () -> Unit,
    state: DemoSheetState = rememberDemoSheetState(),
    problem: Problem? = null,
    asking: String? = null,
    chatWith: Boolean = true,
    opening: String? = null,
    removing: RemoveQuestion? = null,
) {
    DemoSheet(
        onDismissRequest = onDismiss,
        expandable = true,
        state = state,
        pinned = { CardFootView(view.foot, actions, chatWith, removing) },
    ) {
        // registered inside the sheet, after its own, so it is asked first
        val back = actions.onBack
        BackHandler(enabled = back != null) { back?.invoke() }
        BackHandler(enabled = removing != null, onBack = actions.onKeepModel)
        CardBody(view, actions, problem, opening)
    }
    if (asking != null) {
        DemoDialog(
            title = "Cancel the download?",
            text = asking,
            confirmLabel = "Cancel download",
            onConfirm = actions.onConfirmCancel,
            onDismiss = actions.onKeep,
            cancellable = true,
            danger = true,
        )
    }
}

/**
 * The card's scrolling parts, top to bottom, each in the same place in every state (D123: the name, one quiet line, a
 * clear gap, where the model stands, then the page, muted, after a larger gap). The state line is one muted line; it
 * folds away while a download runs and its words fade through as the state changes. Parts that come and go
 * (the line, the choice) unfold and fold, fading, never in one frame.
 */
@Composable
fun ColumnScope.CardBody(view: CardView, actions: CardActions, problem: Problem? = null, opening: String? = null) {
    HeaderPart(view.header, actions)
    Unfold(view.state.text) { text ->
        FadeThrough(text, Modifier.fillMaxWidth().padding(top = DemoSpacing.block)) { shown ->
            Text(
                shown,
                Modifier.fillMaxWidth().testTag("sheet_state"),
                color = LocalDemoColors.current.muted,
                style = DemoType.bodyMedium,
            )
        }
    }
    if (problem != null) {
        Notice(
            problem.text,
            Modifier.testTag("sheet_problem"),
            action = TextAction("OK", actions.onDismissProblem),
            inset = false,
            lead = problem.lead,
        )
    }
    if (opening != null) {
        Notice("Opening $opening…", Modifier.testTag("sheet_opening"), inset = false)
    }
    ShownChoice(view.choice, actions)
    PagePart(view.page, view.header.repo, actions.onLink)
}

/**
 * The foot pinned under the scroll: Get, the ring panel, "Start a chat" over its text actions, or why there is
 * nothing to get. All but the third are one button tall, so nothing moves as a download starts (models audit S18,
 * S29). On the phone the foot grows upward by its text actions; the sheet's top and the card's parts stay put.
 */
@Composable
fun ColumnScope.CardFootView(
    foot: CardFoot,
    actions: CardActions,
    chatWith: Boolean = true,
    removing: RemoveQuestion? = null,
) {
    // a foot that changes kind (Get to the ring panel, the ring panel to "Start a chat") fades through; the ring's
    // own ticks within a kind just update
    val through = @Composable {
        FadeThrough(foot, Modifier.fillMaxWidth(), contentKey = { it::class }, sizeEases = true) { shown ->
            FootOf(shown, actions, chatWith, removing)
        }
    }
    if (isLargeText()) {
        // at large font Get and the ring panel are as tall as the taller of them (models-page design §4.5): Get with
        // its time on a second line and the panel's lines at two lines each are measured beside the one shown
        ReserveTallest(largeFootKinds(foot), Modifier.fillMaxWidth()) { through() }
    } else {
        through()
    }
}

/**
 * Get and the ring panel as large font draws them, to be measured beside the foot shown; the shown one's own words
 * win. None on the phone, where the foot has its own height.
 */
private fun largeFootKinds(foot: CardFoot): List<@Composable () -> Unit> {
    if (foot is CardFoot.OnPhone) return emptyList()
    val none = CardActions()
    val get = foot as? CardFoot.Get ?: CardFoot.Get(RESERVE_GET, enabled = true, time = RESERVE_TIME)
    val panel = (foot as? CardFoot.Download)?.view ?: RESERVE_PANEL
    return listOf({ FootOf(get, none) }, { FootOf(CardFoot.Download(panel), none) })
}

private const val RESERVE_GET = "Get Q4_K_M · 3.4 GB"
private const val RESERVE_TIME = "about 8 min"
private val RESERVE_PANEL =
    DownloadView(DownloadStage.Downloading, "Q4_K_M", 0f, "0.9 of 3.4 GB · 4 min left")

@Composable
private fun FootOf(foot: CardFoot, actions: CardActions, chatWith: Boolean = true, removing: RemoveQuestion? = null) {
    when (foot) {
        // the foot bleeds past the gutter for the ring panel's targets (F130); everything else sits on the gutter
        is CardFoot.Get -> {
            // at large font the time is a line of its own, so the file and its size are never what is cut
            val large = isLargeText()
            val text = if (large && foot.time != null) "${foot.lead}\n${foot.time}" else foot.label
            OnGutter {
                PrimaryButton(
                    text,
                    actions.onGet,
                    Modifier.fillMaxWidth().testTag("get_button"),
                    enabled = foot.enabled,
                    maxLines = if (large) Int.MAX_VALUE else 1,
                )
            }
        }

        is CardFoot.Download -> {
            DownloadPanel(foot.view, actions.onToggle, actions.onCancel, Modifier.testTag("sheet_download"))
        }

        is CardFoot.OnPhone -> {
            OnPhoneFoot(foot, actions, chatWith, removing)
        }

        // the state line already says the model can't chat; the foot says nothing more, holding its height
        CardFoot.CantChat -> {
            OnGutter { FootLine("", Modifier.testTag("cant_chat")) }
        }
    }
}

/**
 * The model on the phone: "Start a chat", the one filled button, over the text actions. Remove turns the whole foot
 * into its question, so nothing else can be tapped while it asks.
 */
@Composable
private fun OnPhoneFoot(foot: CardFoot.OnPhone, actions: CardActions, chatWith: Boolean, removing: RemoveQuestion?) {
    // the question keeps its words while it fades out
    val last = remember { mutableStateOf(removing) }
    SideEffect { if (removing != null) last.value = removing }
    val question = removing ?: last.value
    AcrossGutter {
        ConfirmInPlace(
            asking = removing != null,
            question = question?.title.orEmpty(),
            confirm = TextAction(question?.confirmLabel.orEmpty(), actions.onConfirmRemove),
            onCancel = actions.onKeepModel,
            modifier = Modifier.testTag("remove_question"),
            detail = question?.text,
        ) {
            Column(Modifier.fillMaxWidth().padding(horizontal = DemoSpacing.gutter)) {
                if (foot.chats && chatWith) {
                    PrimaryButton(
                        "Start a chat",
                        actions.onStartChat,
                        Modifier.fillMaxWidth().testTag("chat_with"),
                        maxLines = 1,
                    )
                }
                OnPhoneTextActions(foot, actions)
            }
        }
    }
}

/** What else can be done with the model on the phone, as quiet text centred under "Start a chat". */
@Composable
private fun OnPhoneTextActions(foot: CardFoot.OnPhone, actions: CardActions) {
    FlowRow(
        Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(DemoSpacing.inline, Alignment.CenterHorizontally),
    ) {
        if (foot.another) QuietButton(ANOTHER_SIZE, actions.onAnotherSize, Modifier.testTag("another_size"))
        if (foot.canBeDefault) {
            QuietButton("Use for new chats", actions.onUseForNewChats, Modifier.testTag("use_for_new_chats"))
        }
        if (foot.model != null) {
            QuietButton("Remove", actions.onRemove, Modifier.testTag("remove_model"), QuietButtonStyle.Danger)
        }
    }
}

/** A muted line in place of the foot's button, a button's height. */
@Composable
private fun FootLine(text: String, modifier: Modifier = Modifier) {
    Row(modifier.fillMaxWidth().heightIn(min = DemoSize.button), verticalAlignment = Alignment.CenterVertically) {
        Text(text, color = LocalDemoColors.current.muted, style = DemoType.bodyMedium)
    }
}

/**
 * The name with the model's page on Hugging Face at the end of its row, and one quiet line under it (D123): the maker,
 * what the model can do as icons with no words (a screen reader hears them), and the fit symbol in its colour. The line
 * is held from the first frame, so a maker or a fit arriving moves nothing. The repo is the page's source, at its end.
 * A card a link opened over another has Back above the name (D156).
 */
@Composable
private fun HeaderPart(header: CardHeader, actions: CardActions) {
    // the name's row is as tall as its action, which is gap enough over the line under it
    Column(Modifier.fillMaxWidth().testTag("card_header")) {
        actions.onBack?.let { back -> BackAction(back, Modifier.testTag("card_back"), IconActionStyle.Small) }
        SheetHeader(header.name) {
            IconAction(
                DemoIcons.OpenExternal,
                "Open on Hugging Face",
                actions.onOpenInBrowser,
                Modifier.testTag("card_open_hub"),
                IconActionStyle.Small,
            )
        }
        ModelFactsLine(
            header.maker,
            header.capabilities.map { it.icon() to it.words() },
            Modifier
                .heightIn(min = DemoSize.fitSymbol)
                .testTag("card_facts")
                .then(
                    if (header.maker == null &&
                        header.makerReserved
                    ) {
                        Modifier.testTag("maker_reserved")
                    } else {
                        Modifier
                    },
                ),
            fit = header.fit?.label?.level(),
            fitDescription =
                header.fit
                    ?.label
                    ?.text()
                    .orEmpty(),
        )
    }
}

/**
 * The size choice where the card has one. One that arrives after the card opened ("Another size" on a card for a
 * model on the phone) is the person's own doing: it unfolds and the size Get would fetch is revealed in one motion:
 * the sheet grows with its scroll held when that size isn't in view, and only then, if it still
 * isn't, the least scroll brings it there; in Basic and in Advanced.
 */
@Composable
private fun ShownChoice(choice: ChoiceView?, actions: CardActions) {
    val atOpen = remember { choice != null }
    val still = animationsDisabled()
    Unfold(choice) { shown ->
        val reveal = rememberSheetReveal()
        if (!atOpen) {
            LaunchedEffect(reveal) {
                reveal.reveal(if (still) 0L else (DemoMotion.TEXT_OUT_MILLIS + DemoMotion.STANDARD_MILLIS).toLong())
            }
        }
        ChoicePart(shown, actions, reveal)
    }
}

/** The size choice: Basic's three sizes or every quant, or in their place why there are none. */
@Composable
private fun ChoicePart(choice: ChoiceView, actions: CardActions, reveal: SheetReveal? = null) {
    Stack(DemoSpacing.block, Modifier.fillMaxWidth().testTag("size_choice")) {
        when (val notice = choice.notice) {
            is ChoiceNotice.Failed -> {
                Notice(
                    "Couldn't read this model's sizes.",
                    action = TextAction("Try again", actions.onRetry).takeIf { notice.retryable },
                    inset = false,
                )
            }

            ChoiceNotice.NoFile -> {
                Notice("This model has no file this app can run.", inset = false)
            }

            is ChoiceNotice.OtherSizes, null -> {
                choice.alreadyHere?.let { line -> AlreadyHere(line, actions.onDoneChoosing) }
                SegmentedButton(
                    options = listOf("Basic", "Advanced"),
                    selected = choice.mode.ordinal,
                    onSelect = { actions.onMode(SheetMode.entries[it]) },
                    modifier = Modifier.fillMaxWidth().testTag("mode_switch"),
                )
                ChoiceSizes(choice, actions, reveal)
                if (notice is ChoiceNotice.OtherSizes) {
                    Notice(
                        "Other sizes need the network.",
                        action = TextAction("Try again", actions.onRetry).takeIf { notice.retryable },
                        inset = false,
                    )
                }
            }
        }
    }
}

/**
 * Basic's three sizes and Advanced's every quant: a body that changes kind fades through while the part's height eases
 * between them. The size Get would fetch carries [reveal]'s modifier, in either mode.
 */
@Composable
private fun ChoiceSizes(choice: ChoiceView, actions: CardActions, reveal: SheetReveal?) {
    val target = reveal?.modifier ?: Modifier
    FadeThrough(choice, Modifier.fillMaxWidth(), contentKey = { it.mode }, sizeEases = true) { shown ->
        Stack(DemoSpacing.block, Modifier.fillMaxWidth()) {
            when (shown.mode) {
                SheetMode.Basic -> {
                    shown.tiers.forEach {
                        // a placeholder is never the selected one
                        val selected = it.quant != null && it.quant == shown.selected
                        TierOption(it, selected, actions, if (selected) target else Modifier)
                    }
                }

                SheetMode.Advanced -> {
                    AdvancedQuants(shown, actions, reveal)
                }
            }
        }
    }
}

/**
 * "The 3.4 GB size is on this phone." over the sizes "Another size" opened, which is why another is selected, with
 * Done, the quiet way back to "Start a chat".
 */
@Composable
private fun AlreadyHere(line: String, onDone: () -> Unit) {
    Inline(DemoSpacing.block, Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(
            line,
            Modifier.weight(1f).testTag("already_here"),
            color = LocalDemoColors.current.muted,
            style = DemoType.bodyMedium,
        )
        QuietButton("Done", onDone, Modifier.testTag("done_choosing"), QuietButtonStyle.Outlined)
    }
}

/**
 * One of Basic's sizes: its title, the whole size under it ("3.4 GB"), the fit symbol and a radio mark. A size the
 * upload lacks stays, disabled, as "Not in this upload"; one not yet known holds its place.
 */
@Composable
private fun TierOption(tier: TierView, selected: Boolean, actions: CardActions, modifier: Modifier = Modifier) {
    val quant = tier.quant
    val enabled = quant != null && !tier.onPhone
    val line =
        when {
            tier.missing -> {
                "Not in this upload"
            }

            quant == null -> {
                tier.note.orEmpty()
            }

            else -> {
                listOfNotNull(tier.bytes?.let(Format::size), ON_PHONE.takeIf { tier.onPhone })
                    .joinToString(" · ")
            }
        }
    RowCard(
        modifier.testTag("tier_${tier.tier.name}"),
        selected = selected,
        onClick = if (enabled) ({ actions.onSelect(checkNotNull(quant)) }) else null,
        // a size on the phone looks as Advanced's file on the phone does
        available = !tier.onPhone,
    ) {
        ListRow(
            title = tier.tier.title(),
            subtitle = line,
            // Regular, in the card's quiet type: only the chosen segment above carries weight (D123)
            titleKind = ListRowTitle.Secondary,
            end = tier.fit?.let { fit -> { FitSymbol(fit.label.level(), fit.label.text()) } },
            control = { RadioMark(selected, enabled = enabled) },
        )
    }
}

private fun SizeTier.title() =
    when (this) {
        SizeTier.Smaller -> "Smaller"
        SizeTier.Recommended -> "Recommended"
        SizeTier.Best -> "Best quality"
    }

/**
 * Every quant in the sheet's one scroll (no nested list, models audit S15), its fit column titled "Runs here" (S8),
 * "Recommended" or "On phone" as words under the quant (S2), then the image reader as a matching row.
 */
@Composable
private fun AdvancedQuants(choice: ChoiceView, actions: CardActions, reveal: SheetReveal? = null) {
    val target = reveal?.modifier ?: Modifier
    QuantHeader("Quant", "Size", "Runs here")
    for (quant in choice.quants) {
        val selected = quant.quant == choice.selected
        QuantRow(
            quant = quant.quant,
            size = Format.size(quant.bytes),
            selected = selected,
            modifier = (if (selected) target else Modifier).testTag("quant_row"),
            // a file already on the phone can't be got again, as Basic's tier on the phone can't ("Open")
            included = quant.onPhone,
            onClick = { if (!quant.onPhone) actions.onSelect(quant.quant) },
            note =
                when {
                    quant.onPhone -> "On phone"
                    quant.recommended -> "Recommended"
                    else -> null
                },
            notes = true,
            symbol = { quant.fit?.let { FitSymbol(it.label.level(), it.label.text()) } },
        )
    }
    // the image reader is a fact under the list, not a choice: flat, no card edge, in words
    choice.readerBytes?.let { bytes ->
        QuantRow(
            quant = "Image reader",
            size = Format.size(bytes),
            selected = false,
            modifier = Modifier.testTag("image_reader"),
            included = true,
            flat = true,
            symbol = { Text("Included", color = LocalDemoColors.current.muted, style = DemoType.bodySmall) },
        )
    }
}

/**
 * The model's page under the card's own parts, after a larger gap: a quiet "About" that says whose words follow
 * (models audit S6), the page in page mode, muted and small (D123), and its source, the [repo], at its end; nothing
 * while it isn't known (no bar, S4), and nothing when it couldn't be read: the choice's one notice and its Try again
 * cover it (S20). A tapped link goes to [onLink], which opens a linked model's card or the browser (D156).
 */
@Composable
private fun PagePart(page: PageView, repo: String, onLink: (String) -> Unit) {
    when (page) {
        PageView.Unknown, PageView.None, is PageView.Failed -> {
            Unit
        }

        is PageView.Markdown -> {
            // the page follows the choice at the column's one gap; no push off the compact fold, which left a hole
            // once the sheet was open (D124)
            Stack(DemoSpacing.block, Modifier.fillMaxWidth().padding(top = DemoSpacing.item)) {
                val soft = LocalDemoColors.current.soft
                Text(PAGE_OVERLINE, Modifier.testTag("page_overline"), color = soft, style = DemoType.quietLabel)
                val context = LocalContext.current
                MarkdownText(
                    page.blocks,
                    onCopyCode = { copyToClipboard(context, it) },
                    Modifier.fillMaxWidth().testTag("model_page"),
                    page = true,
                    onLink = onLink,
                )
                Text(
                    "Source: $repo",
                    Modifier.testTag("page_source"),
                    color = soft,
                    style = DemoType.bodySmall,
                    maxLines = 1,
                    overflow = TextOverflow.MiddleEllipsis,
                )
            }
        }
    }
}

internal const val PAGE_OVERLINE = "About"
internal const val ANOTHER_SIZE = "Another size"
private const val HUB_ORIGIN = "https://huggingface.co"
private const val ON_PHONE = "On this phone"
