package com.suhel.llamabro.demo.ui.chat

import androidx.compose.runtime.Immutable
import androidx.compose.runtime.Stable
import androidx.compose.ui.graphics.ImageBitmap
import com.suhel.llamabro.demo.designsystem.patterns.chat.ComposerState
import com.suhel.llamabro.demo.designsystem.patterns.chat.ComposerVoiceActions
import com.suhel.llamabro.demo.runtime.Limit
import com.suhel.llamabro.demo.runtime.LimitAction
import com.suhel.llamabro.demo.text.UiText
import com.suhel.llamabro.demo.ui.library.EmbedderRowActions
import com.suhel.llamabro.demo.ui.models.DownloadLine

/**
 * The top bar: the model's name, the chat's own title (empty until the chat is stored), whether the model is
 * waking, and how far its load has come (0 to 1; null while the SDK hasn't said, and the hairline sweeps).
 */
@Immutable
data class ChatBar(val header: ChatHeader, val title: String, val waking: Boolean, val wakeProgress: Float? = null)

/**
 * Under the messages: whether the chat can be continued, a plain problem line, and the limit line with its button;
 * while the embedder that the line's button started arrives, [embedder] is its download, shown in the line's place.
 */
@Immutable
data class ChatBottom(
    val readOnly: Boolean,
    val problem: ChatProblem?,
    val limit: Limit?,
    val embedder: EmbedderArrival? = null,
)

/**
 * The embedder's download in a chat's line: the [line] over it, its [view], and whether its ✕ is [asking] before it
 * removes it.
 */
@Immutable
data class EmbedderArrival(val line: UiText, val name: String, val view: DownloadLine, val asking: Boolean = false)

/**
 * Everything the chat screen draws apart from the reply being written and the message bar ([ChatLive]): one derived
 * value, so the screen is a function of it.
 */
@Immutable
data class ChatScreenState(val bar: ChatBar, val rows: List<ChatItem>, val busy: Boolean, val bottom: ChatBottom)

/**
 * What changes faster than the screen: a token, a keystroke. Each is read where it is drawn (inside the streaming row,
 * inside the message bar), so only that part recomposes. [thumbnail] decodes a draft picture for its small preview.
 */
@Stable
class ChatLive(
    val streaming: () -> StreamingItem?,
    val draft: () -> ComposerDraft,
    val composer: () -> ComposerState,
    val thumbnail: suspend (String) -> ImageBitmap?,
    /** "Use my library" is on: the bar says so (docs/design/rag.md). */
    val library: () -> Boolean = { false },
    /** The document in the bar. */
    val document: () -> DraftDocument? = { null },
)

/** The screen's own doings: the top bar's, the message bar's, a limit line's button, and a message's. */
@Immutable
class ChatScreenActions(
    val onMenu: () -> Unit = {},
    val onBack: () -> Unit = {},
    val onNewChat: () -> Unit = {},
    /** What can be done to the chat: Rename and Delete. */
    val onChatActions: () -> Unit = {},
    val onSwitcher: () -> Unit = {},
    val onThink: () -> Unit = {},
    val onStarter: (String) -> Unit = {},
    val onText: (String) -> Unit = {},
    val onSend: () -> Unit = {},
    val onStop: () -> Unit = {},
    val onAttach: () -> Unit = {},
    val onRemovePhoto: (String) -> Unit = {},
    val onRemoveDocument: () -> Unit = {},
    val onCancelEdit: () -> Unit = {},
    val onLimitAction: (LimitAction) -> Unit = {},
    val onDismissLimit: () -> Unit = {},
    val onDismissProblem: () -> Unit = {},
    /** The embedder's download in the limit line, as the Library's row acts on it. */
    val embedder: EmbedderRowActions = EmbedderRowActions(),
    /** The message bar's voice controls (D76): record (after the microphone permission), discard, send. */
    val voice: ComposerVoiceActions = ComposerVoiceActions.None,
    val message: MessageActions = MessageActions({}, {}, {}, {}, {}, { _, _ -> }),
)
