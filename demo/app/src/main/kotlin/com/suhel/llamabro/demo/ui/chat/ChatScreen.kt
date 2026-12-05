package com.suhel.llamabro.demo.ui.chat

import androidx.activity.compose.BackHandler
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.createSavedStateHandle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.suhel.llamabro.demo.data.AppLayout
import com.suhel.llamabro.demo.ui.Screens
import com.suhel.llamabro.demo.ui.copyToClipboard
import com.suhel.llamabro.demo.ui.shell.ChatChrome
import kotlinx.coroutines.flow.flowOf

/** Sidebar writes replies on the page; Chat list puts them in bubbles (demo design §4.2). */
fun AppLayout.messageStyle(): MessageStyle = if (this == AppLayout.Sidebar) MessageStyle.Open else MessageStyle.Bubbles

internal enum class Sheet { ChatActions, Switcher, Think, Smaller, Sampling, Attach }

internal data class MenuTarget(val position: Int, val isReply: Boolean)

private val MenuTargetSaver: Saver<MenuTarget?, Any> =
    listSaver(
        save = { if (it == null) emptyList() else listOf(it.position, it.isReply) },
        restore = { if (it.isEmpty()) null else MenuTarget(it[0] as Int, it[1] as Boolean) },
    )

private val ShareRequestSaver: Saver<ShareCardContent?, Any> =
    listSaver(
        save = { if (it == null) emptyList() else listOf(it.text, it.modelName, it.wordsPerSecond) },
        restore = { if (it.isEmpty()) null else ShareCardContent(it[0] as String, it[1] as String, it[2] as Int?) },
    )

/**
 * The conversation, stateful: it opens the chat's engine handle in a view model, turns the view model's flows into
 * [ChatContent]'s state, and owns what is platform (the clipboard, the photo picker) and what is passing (a sheet, a
 * menu, a share card). [chatId] 0 is a new chat, created with its first message.
 */
@Composable
fun ChatScreen(
    screens: Screens,
    chatId: Long,
    chrome: ChatChrome,
    modifier: Modifier = Modifier,
    /** A fixed layout for the rows (screenshots); null follows the layout setting. */
    styleOverride: MessageStyle? = null,
) {
    val style = styleOverride ?: chrome.layout.messageStyle()
    val context = LocalContext.current
    val vm: ChatViewModel =
        viewModel {
            // after process death a new chat's route still says 0: its saved state holds the id its first message made
            val saved = createSavedStateHandle()
            // a new chat opened on a model (its card's "Chat with") starts on it; the chat is made at its first message
            screens.chatViewModel(
                ChatViewModel.chatIdToOpen(saved, chatId),
                chrome.startModel,
                styleOverride?.let(::flowOf),
                saved,
            )
        }
    LaunchedEffect(vm) { vm.handle.chatId.collect { if (it != 0L) chrome.onChatResolved(it) } }
    val state by vm.uiState.collectAsStateWithLifecycle()
    val streaming = vm.streaming.collectAsStateWithLifecycle()
    // snapshot state, read where it is drawn: a keystroke reaches the field in the same frame
    val draft = vm.composer
    val bar = vm.bar.collectAsStateWithLifecycle()
    val open = rememberChatPassing()
    val voice = rememberComposerVoiceActions(vm)
    val library = vm.library.useLibrary.collectAsStateWithLifecycle()
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) { vm.readAloud?.stop() }
    // Back is the question's Cancel (rule 19)
    BackHandler(enabled = state.bottom.embedder?.asking == true) { vm.embedderActions.onAsk(false) }

    val messageActions = rememberMessageActions(vm, open)
    val actions =
        remember(vm, chrome, messageActions, voice) {
            ChatScreenActions(
                onMenu = chrome.onMenu,
                onBack = chrome.onBack,
                onNewChat = chrome.onNewChat,
                onChatActions = { open.sheet.value = Sheet.ChatActions },
                onSwitcher = { open.sheet.value = Sheet.Switcher },
                onThink = { open.sheet.value = Sheet.Think },
                onStarter = vm::sendStarter,
                onText = vm::onText,
                onSend = vm::send,
                onStop = vm::stop,
                onAttach = { open.sheet.value = Sheet.Attach },
                onRemovePhoto = vm::removeAttachment,
                onRemoveDocument = { vm.document?.remove() },
                onCancelEdit = vm::cancelEdit,
                onDismissLimit = { vm.notes.close(vm.limit.value) },
                onDismissProblem = vm.problem::dismiss,
                onLimitAction = { action ->
                    limitAction(action, vm, chrome, context, openSwitcher = { open.sheet.value = Sheet.Switcher }) {
                        open.sheet.value = Sheet.Smaller
                    }
                },
                embedder = vm.embedderActions,
                voice = voice,
                message = messageActions,
            )
        }
    val live =
        remember(vm) {
            ChatLive(
                streaming = { streaming.value },
                draft = { draft.value },
                composer = { vm.composerOf(draft.value, bar.value) },
                thumbnail = vm::thumbnail,
                library = { library.value == true },
                document = { vm.document?.shown?.value },
            )
        }

    ChatContent(state, live, actions, chrome.layout, style, modifier, serving = chrome.serving)
    ChatOverlays(
        screens,
        vm,
        chrome,
        state.rows,
        shownModelName(state.bar.header.name),
        open,
        library.value,
        messageActions,
    )
}

/**
 * What is open over the chat for a moment, kept across rotation: one [sheet], the model [card] the switcher's info
 * action opened (by key), a message's [menu], a reply's [details], a [photo], a [share] under way, and the model a
 * switch would move to while another is served ([stopServingFor], asked first: docs/design/server.md §3).
 */
internal class ChatPassing(
    val sheet: MutableState<Sheet?>,
    val card: MutableState<String?>,
    val menu: MutableState<MenuTarget?>,
    val details: MutableState<Int?>,
    val photo: MutableState<OpenPhoto?>,
    val share: MutableState<ShareCardContent?>,
    val stopServingFor: MutableState<String?>,
)

@Composable
private fun rememberChatPassing() =
    ChatPassing(
        sheet = rememberSaveable { mutableStateOf(null) },
        card = rememberSaveable { mutableStateOf(null) },
        menu = rememberSaveable(stateSaver = MenuTargetSaver) { mutableStateOf(null) },
        details = rememberSaveable { mutableStateOf(null) },
        photo = rememberSaveable(stateSaver = OpenPhotoSaver) { mutableStateOf(null) },
        share = rememberSaveable(stateSaver = ShareRequestSaver) { mutableStateOf(null) },
        stopServingFor = rememberSaveable { mutableStateOf(null) },
    )

/** What a message's own buttons and menu do. */
@Composable
private fun rememberMessageActions(vm: ChatViewModel, open: ChatPassing): MessageActions {
    val context = LocalContext.current
    val playing = vm.player.clip.collectAsStateWithLifecycle()
    val reading = vm.reading.collectAsStateWithLifecycle()
    val talks = vm.talks.collectAsStateWithLifecycle()
    return remember(vm) {
        MessageActions(
            copy = { copyToClipboard(context, it) },
            copyCode = { copyToClipboard(context, it) },
            share = { position ->
                vm.shareText(position)?.let {
                    open.share.value =
                        ShareCardContent(
                            it,
                            vm.shareModelName(position) ?: vm.header.value.name,
                            vm.shareSpeed(position),
                        )
                }
            },
            regenerate = vm::regenerate,
            edit = vm::startEdit,
            openMenu = { position, isReply -> open.menu.value = MenuTarget(position, isReply) },
            report = vm.reports::start,
            details = { position -> open.details.value = position },
            continueReply = vm.handle::continueReply,
            openPhoto = { position, index -> open.photo.value = OpenPhoto(position, index) },
            toggleVoice = vm.player::toggle,
            playing = { playing.value },
            canReadAloud = { vm.readAloud != null && talks.value },
            readAloud = { id, text -> vm.readAloud?.toggle(id, text) },
            reading = { reading.value },
            openSource = vm.library::show,
        )
    }
}
