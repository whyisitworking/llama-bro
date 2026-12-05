package com.suhel.llamabro.demo.ui.chat

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import com.suhel.llamabro.demo.R
import com.suhel.llamabro.demo.chat.NO_MODEL_TITLE
import com.suhel.llamabro.demo.data.AppLayout
import com.suhel.llamabro.demo.data.shownTitle
import com.suhel.llamabro.demo.designsystem.components.BackAction
import com.suhel.llamabro.demo.designsystem.components.DemoIcons
import com.suhel.llamabro.demo.designsystem.components.DownloadRing
import com.suhel.llamabro.demo.designsystem.components.EdgeChip
import com.suhel.llamabro.demo.designsystem.components.IconAction
import com.suhel.llamabro.demo.designsystem.components.TextAction
import com.suhel.llamabro.demo.designsystem.components.TopBar
import com.suhel.llamabro.demo.designsystem.components.TopBarTitle
import com.suhel.llamabro.demo.designsystem.components.TopBarTitleSize
import com.suhel.llamabro.demo.designsystem.components.WakeHairline
import com.suhel.llamabro.demo.designsystem.effects.Reveal
import com.suhel.llamabro.demo.designsystem.effects.TypingDots
import com.suhel.llamabro.demo.designsystem.foundation.DemoSize
import com.suhel.llamabro.demo.designsystem.foundation.DemoSpacing
import com.suhel.llamabro.demo.designsystem.foundation.DemoType
import com.suhel.llamabro.demo.designsystem.foundation.LocalDemoColors
import com.suhel.llamabro.demo.designsystem.layout.BottomBar
import com.suhel.llamabro.demo.designsystem.layout.FloatingFrame
import com.suhel.llamabro.demo.designsystem.layout.Inline
import com.suhel.llamabro.demo.designsystem.layout.Stack
import com.suhel.llamabro.demo.designsystem.layout.bottomOnly
import com.suhel.llamabro.demo.designsystem.layout.isLargeText
import com.suhel.llamabro.demo.designsystem.patterns.chat.ChatDownloadStrip
import com.suhel.llamabro.demo.designsystem.patterns.chat.Composer
import com.suhel.llamabro.demo.designsystem.patterns.chat.DocumentChip
import com.suhel.llamabro.demo.designsystem.patterns.chat.InitialAvatar
import com.suhel.llamabro.demo.designsystem.patterns.chat.JumpToLatest
import com.suhel.llamabro.demo.designsystem.patterns.chat.LimitLine
import com.suhel.llamabro.demo.designsystem.patterns.chat.Thumbnail
import com.suhel.llamabro.demo.models.Format
import com.suhel.llamabro.demo.runtime.Limit
import com.suhel.llamabro.demo.runtime.LimitAction
import com.suhel.llamabro.demo.text.UiText
import com.suhel.llamabro.demo.text.asUiText
import com.suhel.llamabro.demo.text.resolve
import com.suhel.llamabro.demo.text.uiText
import com.suhel.llamabro.demo.ui.library.EmbedderArrivingRow

/**
 * The conversation, stateless: the top bar with the model's name, the messages, the limit line and the message bar
 * (demo design §4.3 and §4.4), the messages running edge to edge under the two floating bars (D148). What it draws
 * is [state]; what changes faster is read from [live] where it is drawn; what the user does goes to [actions].
 */
@Composable
fun ChatContent(
    state: ChatScreenState,
    live: ChatLive,
    actions: ChatScreenActions,
    layout: AppLayout,
    style: MessageStyle,
    modifier: Modifier = Modifier,
    /** The server runs: the menu has a dot (D247). */
    serving: Boolean = false,
) {
    val jump = remember { JumpToEnd() }
    FloatingFrame(
        top = {
            Column {
                val strip = if (isLargeText()) StripDownload.of(state.bar.header) else null
                ChatTopBar(state.bar.shown(), layout, actions, nameAlone = strip != null, serving = serving)
                Reveal(strip) {
                    // the switcher opens, as the title opens it
                    val tag = Modifier.testTag("download_strip")
                    ChatDownloadStrip(it.fraction, it.words?.resolve(), it.label.resolve(), actions.onSwitcher, tag)
                }
                WakeHairline(state.bar.waking, progress = state.bar.wakeProgress)
            }
        },
        bottom = { BottomArea(state, live, actions) },
        modifier = modifier.fillMaxSize().testTag("chat_screen"),
        // the way back to the latest message floats over the messages, outside them, as glass (D148)
        overlay = { bars ->
            JumpToLatest(
                visible = jump.visible(),
                onClick = { jump.onClick() },
                modifier =
                    Modifier
                        .align(Alignment.BottomCenter)
                        .padding(bars.bottomOnly())
                        .testTag("jump_to_latest"),
            )
        },
    ) { bars ->
        if (state.rows.isEmpty()) {
            Box(Modifier.fillMaxSize().padding(bars)) { EmptyChat(actions.onStarter) }
        } else {
            MessageList(state.rows, state.busy, live.streaming, style, actions.message, bars, jump)
        }
    }
}

/** Under the messages, above the keyboard: a problem line, the limit line, and the message bar unless read-only. */
@Composable
private fun BottomArea(state: ChatScreenState, live: ChatLive, actions: ChatScreenActions) {
    BottomBar {
        // a problem or a note unfolds above the bar when it arrives and folds away when it is fixed or closed
        Reveal(state.bottom.problem) { problem ->
            LimitLine(
                problem.line.resolve(),
                null,
                // it answers what the person just did, and nothing else on the bar says it
                Modifier
                    .testTag("problem_line")
                    .semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite },
                onDismiss = actions.onDismissProblem.takeIf { problem.dismissible },
            )
        }
        val embedder = state.bottom.embedder
        if (embedder != null) {
            // the line's own download, until the embedder is on the phone and the line goes (rule 23)
            LimitLine(embedder.line.resolve(), Modifier.testTag("embedder_line")) {
                EmbedderArrivingRow(embedder.name, embedder.view, embedder.asking, actions.embedder)
            }
        } else {
            Reveal(state.bottom.limit) { LimitRow(it, actions.onLimitAction, actions.onDismissLimit) }
        }
        if (!state.bottom.readOnly) ComposerArea(shownModelName(state.bar.header.name), live, actions)
    }
}

/**
 * [this] bar as the person reads it, in the phone's language: a new chat with no model yet says to choose one, and a
 * title that is still a placeholder (D220) is said as such ([shownTitle]); what is stored stays as it is.
 */
@Composable
@ReadOnlyComposable
internal fun ChatBar.shown(): ChatBar =
    copy(
        header = header.copy(name = shownModelName(header.name)),
        title = title.takeIf { it.isNotEmpty() }?.let { shownTitle(it).resolve() }.orEmpty(),
    )

/** A model's [name] as the header says it: [NO_MODEL_TITLE] in the phone's language, any other name as it is. */
@Composable
@ReadOnlyComposable
internal fun shownModelName(name: String): String =
    if (name == NO_MODEL_TITLE) stringResource(R.string.chat_choose_a_model) else name

/**
 * The model's name (a switcher on tap), the way back or to the chats, the download's ring, a new chat, and last the
 * chat's own menu (D224). A chat that isn't stored has nothing to rename or delete, so it has no menu: a stored chat's
 * title is never empty. While the download is in the strip under the bar ([nameAlone]), the title is the
 * model's name alone.
 */
@Composable
private fun ChatTopBar(
    bar: ChatBar,
    layout: AppLayout,
    actions: ChatScreenActions,
    nameAlone: Boolean,
    serving: Boolean,
) {
    val sidebar = layout == AppLayout.Sidebar
    // the name is as big as it is under a chat's title, so every name has the room it has there
    val titled = if (nameAlone) bar.copy(header = ChatHeader(bar.header.name, null, null), title = "") else bar
    TopBar(
        title = {
            if (sidebar) {
                SidebarTitle(
                    titled,
                    actions.onSwitcher,
                    if (nameAlone) TopBarTitleSize.Small else TopBarTitleSize.Compact,
                )
            } else {
                ChatListTitle(
                    titled,
                    actions.onSwitcher,
                    if (nameAlone) TopBarTitleSize.Compact else TopBarTitleSize.Page,
                )
            }
        },
        start = {
            if (sidebar) {
                IconAction(
                    DemoIcons.Menu,
                    stringResource(R.string.common_chats),
                    actions.onMenu,
                    mark = stringResource(R.string.common_server_running).takeIf { serving },
                )
            } else {
                BackAction(actions.onBack)
            }
        },
        end = {
            Inline(DemoSpacing.block) {
                if (sidebar) IconAction(DemoIcons.NewChat, stringResource(R.string.common_new_chat), actions.onNewChat)
                if (bar.title.isNotEmpty()) {
                    IconAction(DemoIcons.More, stringResource(R.string.chat_options), actions.onChatActions)
                }
            }
        },
    )
}

/**
 * The Sidebar layout's title, small (D159): the chat's name on one line over its model's, dimmer, which has the
 * download's ring and words with it while the model arrives. A chat not yet named shows its model's name alone, on two
 * lines if it needs them: which model answers must be read, not guessed (D150).
 */
@Composable
private fun SidebarTitle(bar: ChatBar, onSwitcher: () -> Unit, size: TopBarTitleSize) {
    val modelName = bar.header.name
    TopBarTitle(
        bar.title.ifEmpty { modelName },
        subtitle = modelName.takeIf { bar.title.isNotEmpty() },
        onClick = onSwitcher,
        lines = if (bar.title.isEmpty()) 2 else 1,
        size = size,
        modifier = Modifier.testTag("model_title"),
        trailing = downloadIndicator(bar.header),
    )
}

/** The chat list layout's title: the chat's own title over the model's name, beside the model's initial. */
@Composable
private fun ChatListTitle(bar: ChatBar, onSwitcher: () -> Unit, size: TopBarTitleSize) {
    val modelName = bar.header.name
    Inline(DemoSpacing.block) {
        InitialAvatar(modelName.firstOrNull { it.isLetterOrDigit() }?.uppercase() ?: "?")
        TopBarTitle(
            bar.title.ifEmpty { modelName },
            subtitle = if (bar.title.isEmpty()) null else modelName,
            onClick = onSwitcher,
            modifier = Modifier.weight(1f).testTag("model_title"),
            size = size,
            trailing = downloadIndicator(bar.header),
        )
    }
}

/** What goes with the model's name in the title: its ring and words while the model downloads; null otherwise. */
private fun downloadIndicator(header: ChatHeader): (@Composable () -> Unit)? =
    header.downloadFraction?.let { fraction -> { DownloadIndicator(fraction, header.share, header.timeLeft) } }

/** The download's ring and percentage. Inside the title it stays a stop of its own, read apart from the names. */
@Composable
private fun DownloadIndicator(fraction: Float, share: String?, timeLeft: UiText?) {
    val label = Format.dottedText(uiText(R.string.common_arriving), share?.asUiText(), timeLeft).resolve()
    Inline(DemoSpacing.inline, Modifier.testTag("download_ring").semantics(mergeDescendants = true) {}) {
        DownloadRing(fraction, label = label, size = DemoSize.rowRing)
        // the ring already says it, with the time left, to a screen reader; the bar shows the percentage alone
        share?.let {
            Text(
                it,
                Modifier.clearAndSetSemantics { },
                color = LocalDemoColors.current.muted,
                // where a narrow title has no room for it (a small phone at a large font), it runs on into the pill's
                // own padding rather than break
                softWrap = false,
                overflow = TextOverflow.Visible,
                style = DemoType.bodySmall,
            )
        }
    }
}

/** The line's link, which does what it says through [onAction]; null for a note, which only its ✕ closes. */
@Composable
internal fun Limit.link(onAction: (LimitAction) -> Unit): TextAction? =
    action?.let { act -> actionLabel?.let { label -> TextAction(label.resolve()) { onAction(act) } } }

/**
 * A limit's line and its button, which does what the limit says (switch, get a model, add a token, retry); a note
 * ([Limit.dismissible]) also has a close button.
 */
@Composable
private fun LimitRow(limit: Limit, onAction: (LimitAction) -> Unit, onDismiss: () -> Unit) {
    LimitLine(
        limit.line.resolve(),
        limit.link(onAction),
        // read out as it appears, as the problem line is: a refusal or a note answers what the person just did
        modifier =
            Modifier
                .testTag("limit_line")
                .semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite },
        secondAction = limit.secondLabel?.let { label -> TextAction(label.resolve()) { limit.second?.let(onAction) } },
        onDismiss = onDismiss.takeIf { limit.dismissible },
    )
}

/**
 * The message bar, with the edit line above it and the draft's pictures inside it. It reads the draft here, so typing
 * recomposes this and nothing else.
 */
@Composable
private fun ComposerArea(modelName: String, live: ChatLive, actions: ChatScreenActions) {
    val draft = live.draft()
    val library = live.library()
    val document = live.document()
    Stack(DemoSpacing.block) {
        Reveal(draft.editing) {
            LimitLine(
                stringResource(R.string.chat_editing),
                TextAction(stringResource(R.string.common_cancel), actions.onCancelEdit),
            )
        }
        Composer(
            state = live.composer(),
            placeholder =
                if (modelName.isEmpty()) {
                    stringResource(R.string.common_message)
                } else {
                    stringResource(R.string.chat_message_model, modelName)
                },
            onTextChange = actions.onText,
            onSend = actions.onSend,
            onStop = actions.onStop,
            onAttach = actions.onAttach,
            onThink = actions.onThink,
            modifier = Modifier.testTag("composer"),
            voice = actions.voice,
            attachments =
                if (draft.attachments.isEmpty() && !library) {
                    null
                } else {
                    { AttachedRow(draft.attachments, library, live.thumbnail, actions.onRemovePhoto) }
                },
            document =
                document?.let {
                    { DocumentChip(it.label.view(), Modifier.testTag("draft_document"), actions.onRemoveDocument) }
                },
        )
    }
}

/**
 * What is attached to the message being written, inside the bar: "Library" while the chat answers from it (turned off
 * in the **+** menu), then a small picture each, with a ✕ to take it back.
 */
@Composable
private fun AttachedRow(
    names: List<String>,
    library: Boolean,
    thumbnail: suspend (String) -> ImageBitmap?,
    onRemove: (String) -> Unit,
) {
    Inline(DemoSpacing.block, Modifier.testTag("attachments")) {
        if (library) EdgeChip(stringResource(R.string.common_library), Modifier.testTag("library_on"))
        for (name in names) PhotoThumb(name, thumbnail, onRemove)
    }
}

@Composable
private fun PhotoThumb(name: String, thumbnail: suspend (String) -> ImageBitmap?, onRemove: (String) -> Unit) {
    val picture by produceState<ImageBitmap?>(null, name) { value = thumbnail(name) }
    Thumbnail(
        picture,
        stringResource(R.string.chat_attached_photo),
        stringResource(R.string.chat_remove_photo),
        { onRemove(name) },
    )
}

/** The streaming row's content type, and its key until the reply's message id is known. */
internal const val STREAMING = "streaming"

/**
 * The reply being written, in its own row: it reads [streaming] here, so a token redraws this and nothing above. Until
 * the first word (the model wakes, then reads the prompt) the typing dots hold its place.
 */
@Composable
internal fun StreamingHost(streaming: () -> StreamingItem?, style: MessageStyle, actions: MessageActions) {
    streaming()?.let { StreamingRow(it, style, actions) } ?: TypingDots(Modifier.testTag("typing"))
}
