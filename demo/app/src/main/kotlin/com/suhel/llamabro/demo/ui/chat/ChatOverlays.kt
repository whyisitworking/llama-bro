package com.suhel.llamabro.demo.ui.chat

import android.Manifest
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.suhel.llamabro.demo.R
import com.suhel.llamabro.demo.chat.Thinking
import com.suhel.llamabro.demo.designsystem.components.DemoIcons
import com.suhel.llamabro.demo.designsystem.components.TextAction
import com.suhel.llamabro.demo.designsystem.patterns.chat.ComposerVoiceActions
import com.suhel.llamabro.demo.designsystem.patterns.chat.ThinkLevel
import com.suhel.llamabro.demo.designsystem.patterns.sheets.DetailsSheet
import com.suhel.llamabro.demo.designsystem.patterns.sheets.MenuBody
import com.suhel.llamabro.demo.designsystem.patterns.sheets.MenuField
import com.suhel.llamabro.demo.designsystem.patterns.sheets.MenuFieldError
import com.suhel.llamabro.demo.designsystem.patterns.sheets.MenuItem
import com.suhel.llamabro.demo.designsystem.patterns.sheets.MenuSheet
import com.suhel.llamabro.demo.library.TextImport
import com.suhel.llamabro.demo.models.Names
import com.suhel.llamabro.demo.models.SizeTier
import com.suhel.llamabro.demo.runtime.LimitAction
import com.suhel.llamabro.demo.text.resolve
import com.suhel.llamabro.demo.ui.Screens
import com.suhel.llamabro.demo.ui.launchOr
import com.suhel.llamabro.demo.ui.models.ModelCardStack
import com.suhel.llamabro.demo.ui.models.ModelEntry
import com.suhel.llamabro.demo.ui.models.rememberSheetViewModelOwner
import com.suhel.llamabro.demo.ui.shell.ChatActionsSheet
import com.suhel.llamabro.demo.ui.shell.ChatChrome
import com.suhel.llamabro.hub.HfModel

/** What opens over the chat: its sheets, the attach menu, a passage, a question, a menu, a photo, voice, a share. */
@Composable
internal fun ChatOverlays(
    screens: Screens,
    vm: ChatViewModel,
    chrome: ChatChrome,
    rows: List<ChatItem>,
    modelName: String,
    open: ChatPassing,
    usesLibrary: Boolean?,
    messageActions: MessageActions,
) {
    val context = LocalContext.current
    val picker =
        rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri -> uri?.let(vm::attach) }
    val filePicker =
        rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
            uri?.let(vm::attachDocument)
        }
    val passage by vm.library.passage.collectAsStateWithLifecycle()
    var sheet by open.sheet
    var card by open.card
    ChatSheets(screens, vm, chrome, sheet, { sheet = it }, card, { card = it }) {
        open.stopServingFor.value = it.toString()
    }
    if (sheet == Sheet.Attach) {
        val photos by vm.handle.offersPhotos.collectAsStateWithLifecycle()
        AttachMenu(
            usesLibrary,
            onPhoto =
                {
                    picker.launchOr(
                        PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly),
                        vm.problem::photoPickerMissing,
                    )
                }.takeIf { photos },
            onDocument = { filePicker.launchOr(TextImport.PICKER_TYPES, vm.problem::filePickerMissing) },
            vm.library::setUseLibrary,
            onDismiss = { sheet = null },
        )
    }
    passage?.let { PassageSheet(it, onDismiss = { vm.library.show(null) }) }
    open.stopServingFor.value?.let { key ->
        StopServingQuestion(vm, HfModel.parse(key)) { open.stopServingFor.value = null }
    }
    open.menu.value?.let { target ->
        MessageMenu(target, rows, messageActions, vm.reports, onDismiss = { open.menu.value = null })
    }
    open.details.value?.let { position ->
        ReplyDetailsSheet(position, rows, onDismiss = { open.details.value = null })
    }
    open.photo.value?.let { target ->
        PhotoHost(
            target,
            rows,
            onPageChange = { open.photo.value = target.copy(index = it) },
            onClose = { open.photo.value = null },
        )
    }
    VoiceOverlay(vm, modelName) { action -> limitAction(action, vm, chrome, context, {}, {}) }
    ShareCardRenderer(open.share.value) { open.share.value = null }
}

/** The chat's sheets: one of [sheet] at a time, and the card the switcher's info action opened ([card], by key). */
@Composable
@Suppress("LongParameterList") // the sheet states and their setters, kept by the screen across rotation
private fun ChatSheets(
    screens: Screens,
    vm: ChatViewModel,
    chrome: ChatChrome,
    sheet: Sheet?,
    onSheet: (Sheet?) -> Unit,
    card: String?,
    onCard: (String?) -> Unit,
    onAskStopServing: (HfModel) -> Unit,
) {
    // the switcher's state serves the sheet and the card it opens, so it lives while either is shown
    val switcher = if (sheet == Sheet.Switcher || card != null) rememberSwitcher(screens, vm) else null
    when (sheet) {
        Sheet.ChatActions -> {
            ChatActionsHost(vm, chrome, onDismiss = { onSheet(null) })
        }

        Sheet.Switcher -> {
            SwitcherHost(
                checkNotNull(switcher),
                vm,
                chrome,
                onSampling = { onSheet(Sheet.Sampling) },
                onSwitch = { key ->
                    val asks = vm.serving.switchStopsServing(key) != null
                    if (asks) onAskStopServing(key) else vm.handle.switchModel(key)
                },
                onInfo = { key ->
                    onSheet(null)
                    onCard(key.toString())
                },
                onDismiss = { onSheet(null) },
            )
        }

        Sheet.Sampling -> {
            SamplingHost(screens, vm, onDismiss = { onSheet(null) })
        }

        Sheet.Think -> {
            val bar by vm.bar.collectAsStateWithLifecycle()
            ThinkMenu(bar.think ?: ThinkLevel.Off, vm::setThink) { onSheet(null) }
        }

        Sheet.Smaller -> {
            SmallerHost(screens, vm, onDismiss = { onSheet(null) })
        }

        // the screen draws it: it opens the photo picker the screen owns
        Sheet.Attach, null -> {
            Unit
        }
    }
    card?.let { key -> CardHost(screens, checkNotNull(switcher), HfModel.parse(key), onDismiss = { onCard(null) }) }
}

/**
 * Rename and Delete for the chat on screen, the same sheet a long press on it in a chat list opens. It closes if the
 * chat goes meanwhile: an unstored chat has no title and nothing to act on.
 */
@Composable
private fun ChatActionsHost(vm: ChatViewModel, chrome: ChatChrome, onDismiss: () -> Unit) {
    val chatId by vm.handle.chatId.collectAsStateWithLifecycle()
    val title by vm.title.collectAsStateWithLifecycle()
    if (title.isEmpty()) {
        CloseWhenGone(Unit, onDismiss)
        return
    }
    ChatActionsSheet(chatId, title, onDismiss, chrome.onRename, chrome.onDelete)
}

/** What a limit line's button does. */
internal fun limitAction(
    action: LimitAction,
    vm: ChatViewModel,
    chrome: ChatChrome,
    context: Context,
    openSwitcher: () -> Unit,
    openSmaller: () -> Unit,
) {
    when (action) {
        LimitAction.TrySmallerSize -> openSmaller()
        LimitAction.SwitchModel -> openSwitcher()
        LimitAction.AddToken -> chrome.onToken()
        LimitAction.StartNewChat -> chrome.onNewChat()
        LimitAction.OpenProcessorSettings -> chrome.onProcessor()
        LimitAction.Retry -> vm.retry()
        LimitAction.OpenAppSettings -> openAppSettings(context)
        LimitAction.StopServing -> vm.serving.stopAndRetry()
        LimitAction.GetEmbedder -> vm.handle.getEmbedder()
    }
}

/**
 * "Stop serving <served> to use <other>?", for a switch to [to] while another model is served. Serving that ended
 * meanwhile needs no question: it closes.
 */
@Composable
private fun StopServingQuestion(vm: ChatViewModel, to: HfModel, onDone: () -> Unit) {
    val served = vm.serving.switchStopsServing(to)
    if (served == null) {
        CloseWhenGone(to, onDone)
        return
    }
    StopServingDialog(
        served,
        Names.of(to),
        onStop = {
            onDone()
            vm.serving.stopAndSwitch(to)
        },
        onCancel = onDone,
    )
}

/**
 * The bar's voice controls: dictation (D140), voice messages (D76, D192) and voice mode (D100). Each asks for the
 * microphone the first time, then starts, except a hold: its finger has lifted by then, so the line about the mic says
 * to hold it. The mic's record action has no finger to lift, and records. Refused, a line offers Android's settings for
 * the app, until the person comes back with the microphone allowed. Leaving the screen stops a recording and keeps it
 * in the bar, never sent by itself.
 */
@Composable
internal fun rememberComposerVoiceActions(vm: ChatViewModel): ComposerVoiceActions {
    val voice = vm.voice
    val dictation = vm.dictation
    val context = LocalContext.current
    // the answer may come to a new activity, as the phone can be turned while the system asks
    var asked by rememberSaveable { mutableStateOf(MicUse.Hold) }
    val ask =
        rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            if (granted) voice?.allowed() else voice?.refused()
            when (asked.takeIf { granted }) {
                // the finger lifted while the system asked: the next hold records
                MicUse.Hold -> Unit

                MicUse.Record -> voice?.start()

                MicUse.Talk -> vm.voiceMode.open()

                MicUse.Dictate -> dictation?.start()

                null -> Unit
            }
        }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { if (hasMicrophone(context)) voice?.allowed() }
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) {
        voice?.pause()
        dictation?.leave()
    }
    return remember(vm, context, ask) {
        val mayUse = { use: MicUse ->
            hasMicrophone(context).also { allowed ->
                if (allowed) {
                    voice?.allowed()
                } else {
                    asked = use
                    ask.launch(Manifest.permission.RECORD_AUDIO)
                }
            }
        }
        val talk = { if (mayUse(MicUse.Talk)) vm.voiceMode.open() }
        if (voice == null) {
            ComposerVoiceActions.None.copy(onTalk = talk)
        } else {
            ComposerVoiceActions(
                onDictate = dictation?.let { d -> { if (mayUse(MicUse.Dictate)) d.start() } },
                onFinishDictation = { dictation?.finish() },
                onDiscardDictation = { dictation?.discard() },
                onHold = { mayUse(MicUse.Hold) && voice.start() },
                onRecord = { if (mayUse(MicUse.Record)) voice.start() },
                onRecordRelease = voice::release,
                onRecordInterrupted = voice::pause,
                onDiscard = voice::discard,
                onSend = voice::send,
                onTalk = talk,
            )
        }
    }
}

/** What the microphone permission was asked for. */
private enum class MicUse { Hold, Record, Talk, Dictate }

private fun hasMicrophone(context: Context): Boolean =
    ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED

/** Android's own page for the app, where a refused permission is given (D76). */
private fun openAppSettings(context: Context) {
    val intent =
        Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    try {
        context.startActivity(intent)
    } catch (_: ActivityNotFoundException) {
        Unit // a phone without that page: the line stays, and the system's own settings still have the switch
    }
}

/**
 * "Smaller size" (beside "Try again"): this model's own sheet, on Smaller; Get starts it and the chat moves to it. No
 * "Chat with": the chat already runs this model, and a card its page's links open has none either. Only a size of the
 * chat's own model moves the chat: Get on another model's card just downloads it.
 */
@Composable
private fun SmallerHost(screens: Screens, vm: ChatViewModel, onDismiss: () -> Unit) {
    val current by vm.handle.current.collectAsStateWithLifecycle()
    val name by vm.handle.name.collectAsStateWithLifecycle()
    val key = current ?: return
    ModelCardStack(
        screens,
        // the chat's own file, so the card follows it rather than another quant of its repo
        ModelEntry.ofKey(key, name).copy(key = key),
        onStarted = { started -> if (started.repo.equals(key.repo, ignoreCase = true)) vm.handle.switchModel(started) },
        onDismiss = onDismiss,
        onChatWith = null,
        startTier = SizeTier.Smaller,
    )
}

/** The switcher's view model, kept while the sheet or the card it opened is shown; clear of the screen's rotation. */
@Composable
private fun rememberSwitcher(screens: Screens, vm: ChatViewModel): SwitcherViewModel =
    viewModel(viewModelStoreOwner = rememberSheetViewModelOwner("switcher")) { screens.switcherViewModel(vm.handle) }

@Composable
private fun SwitcherHost(
    switcher: SwitcherViewModel,
    vm: ChatViewModel,
    chrome: ChatChrome,
    onSampling: () -> Unit,
    onSwitch: (HfModel) -> Unit,
    onInfo: (HfModel) -> Unit,
    onDismiss: () -> Unit,
) {
    val library by switcher.library.collectAsStateWithLifecycle()
    val current by vm.handle.current.collectAsStateWithLifecycle()
    val facts by switcher.facts.collectAsStateWithLifecycle()
    val inMemory by switcher.inMemory.collectAsStateWithLifecycle()
    val replying by switcher.replying.collectAsStateWithLifecycle()
    val chatSampling by switcher.chatSampling.collectAsStateWithLifecycle()
    ModelSwitcherSheet(
        library = library.orEmpty(),
        current = current,
        facts = facts,
        onSwitch = onSwitch,
        onUseForNewChats = { key -> switcher.pinDefault(key.toString()) },
        onInfo = onInfo,
        onGetMore = chrome.onGetModels,
        onDismiss = onDismiss,
        memory = SheetMemory(inMemory, replying, switcher::unload),
        sampling = chatSampling?.let { SheetSampling(it.values.size, onSampling) },
    )
}

/**
 * The card of a model on the phone, opened from the switcher's info action (models-page design §7). No "Chat with":
 * switching is the switcher's own tap. Another size got here lands on the phone and shows in the switcher; the chat
 * stays on its model. A model removed meanwhile closes the card.
 */
@Composable
private fun CardHost(screens: Screens, switcher: SwitcherViewModel, key: HfModel, onDismiss: () -> Unit) {
    val library by switcher.library.collectAsStateWithLifecycle()
    val shelf = library ?: return // not read yet
    val model = shelf.firstOrNull { it.key == key }
    if (model == null) {
        CloseWhenGone(Unit, onDismiss)
        return
    }
    ModelCardStack(screens, ModelEntry.of(model), onStarted = {}, onDismiss = onDismiss, onChatWith = null)
}

/** The chat's sampling sheet, at the chat's Think level; it closes if the chat has no model or no row yet. */
@Composable
private fun SamplingHost(screens: Screens, vm: ChatViewModel, onDismiss: () -> Unit) {
    val key by vm.handle.current.collectAsStateWithLifecycle()
    val chatId by vm.handle.chatId.collectAsStateWithLifecycle()
    val think by vm.handle.think.collectAsStateWithLifecycle()
    val k = key
    if (k == null || chatId == 0L) {
        CloseWhenGone(Unit, onDismiss)
        return
    }
    val sampling =
        viewModel(viewModelStoreOwner = rememberSheetViewModelOwner("sampling:$chatId:$k")) {
            screens.chatSamplingViewModel(chatId, k)
        }
    val layers by sampling.layers.collectAsStateWithLifecycle()
    layers?.let { l ->
        ChatSamplingSheet(
            l,
            Thinking.thinks(think),
            onChange = sampling::change,
            onReset = sampling::reset,
            onDismiss = onDismiss,
        )
    }
}

/**
 * The long-press menu of a message: its text is looked up in [rows], and the menu closes if the message is gone. A
 * reply's Report row turns the same sheet into a step with a note field, as a chat's Rename does (D265); a report sent
 * closes it, and one that failed keeps the note.
 */
@Composable
private fun MessageMenu(
    target: MenuTarget,
    rows: List<ChatItem>,
    actions: MessageActions,
    reports: ReplyReports,
    onDismiss: () -> Unit,
) {
    val text = rows.firstNotNullOfOrNull { messageText(it, target) }
    if (text == null) {
        CloseWhenGone(target, onDismiss) // the message is gone (a regenerate, an edit): close the menu
        return
    }
    val step by reports.step.collectAsStateWithLifecycle()
    val reporting = step?.takeIf { target.isReply && it.position == target.position }
    val items = messageActions(text, target.position, target.isReply, actions, onDismiss)
    val close = {
        reports.close()
        onDismiss()
    }
    MenuSheet(
        if (reporting != null) stringResource(R.string.chat_report_reply) else messageTitle(target.isReply),
        items,
        close,
        Modifier.testTag("message_menu"),
        field = reporting?.let { reportField(it, reports::edit) { reports.send(onDismiss) } },
    )
}

/** The report step's field in the rows' place: the note, Send report (off while one is on its way) and a failure. */
@Composable
internal fun reportField(step: ReportStep, onNote: (String) -> Unit, onSend: () -> Unit) =
    MenuField(
        value = step.note,
        onValue = onNote,
        placeholder = stringResource(R.string.chat_report_note_hint),
        save = TextAction(stringResource(R.string.chat_report_send), onSend),
        canSave = !step.sending,
        error =
            MenuFieldError(
                stringResource(R.string.chat_report_not_sent),
                stringResource(R.string.common_try_again_sentence),
            ).takeIf { step.failed },
    )

/** A reply's details, looked up in [rows] by its position; the sheet closes if the reply is gone. */
@Composable
private fun ReplyDetailsSheet(position: Int, rows: List<ChatItem>, onDismiss: () -> Unit) {
    val reply = rows.firstOrNull { it is ReplyItem && it.position == position } as ReplyItem?
    if (reply == null || reply.details.isEmpty()) {
        CloseWhenGone(position, onDismiss)
        return
    }
    DetailsSheet(
        stringResource(R.string.chat_reply_details),
        reply.details.map { it.label.resolve() to it.value.resolve() },
        onDismiss,
        "reply_details",
    )
}

private fun messageText(item: ChatItem, target: MenuTarget): String? =
    when {
        item is UserItem && !target.isReply && item.position == target.position -> item.text
        item is ReplyItem && target.isReply && item.position == target.position -> item.text
        else -> null
    }

/** A reply can be copied, shared, regenerated and reported; a question can be copied and edited. */
@Composable
fun ColumnScope.MessageMenuContent(
    text: String,
    position: Int,
    isReply: Boolean,
    actions: MessageActions,
    onDone: () -> Unit,
) = MenuBody(
    messageTitle(isReply),
    messageActions(text, position, isReply, actions, onDone),
    Modifier.testTag("message_menu"),
)

@Composable
private fun messageTitle(isReply: Boolean) =
    stringResource(if (isReply) R.string.common_reply else R.string.common_message)

@Composable
private fun messageActions(
    text: String,
    position: Int,
    isReply: Boolean,
    actions: MessageActions,
    onDone: () -> Unit,
): List<MenuItem> {
    val copy =
        MenuItem.Action(stringResource(R.string.chat_copy), DemoIcons.Copy, { actions.copy(text).also { onDone() } })
    return if (isReply) {
        listOf(
            copy,
            MenuItem.Action(
                stringResource(R.string.chat_share),
                DemoIcons.Share,
                { actions.share(position).also { onDone() } },
            ),
            MenuItem.Action(
                stringResource(R.string.chat_regenerate),
                DemoIcons.Regenerate,
                { actions.regenerate(position).also { onDone() } },
            ),
            // not closed: the sheet turns into the report's step (D265)
            MenuItem.Action(
                stringResource(R.string.chat_report_reply),
                DemoIcons.Report,
                { actions.report(position) },
                subtitle = stringResource(R.string.chat_report_reply_detail),
            ),
        )
    } else {
        listOf(
            copy,
            MenuItem.Action(
                stringResource(R.string.chat_edit),
                DemoIcons.Edit,
                { actions.edit(position).also { onDone() } },
            ),
        )
    }
}

/**
 * Closes an overlay whose target is gone (a regenerate or an edit took the message, the model left the phone), so it
 * never draws empty: [close] runs once for each [key].
 */
@Composable
internal fun CloseWhenGone(key: Any?, close: () -> Unit) {
    LaunchedEffect(key) { close() }
}
