package com.suhel.llamabro.demo.ui.chat

import android.net.Uri
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.State
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.graphics.ImageBitmap
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.suhel.llamabro.demo.audio.VoicePlayer
import com.suhel.llamabro.demo.audio.VoiceRecorder
import com.suhel.llamabro.demo.chat.ChatEngine
import com.suhel.llamabro.demo.chat.ChatModelState
import com.suhel.llamabro.demo.chat.ChatServing
import com.suhel.llamabro.demo.chat.ClosedNotes
import com.suhel.llamabro.demo.chat.Limit
import com.suhel.llamabro.demo.chat.Limits
import com.suhel.llamabro.demo.chat.NewChatChoices
import com.suhel.llamabro.demo.chat.RetryTarget
import com.suhel.llamabro.demo.chat.StreamingReply
import com.suhel.llamabro.demo.data.MessageKind
import com.suhel.llamabro.demo.designsystem.patterns.chat.ComposerState
import com.suhel.llamabro.demo.designsystem.patterns.chat.DictationBar
import com.suhel.llamabro.demo.designsystem.patterns.chat.MarkdownBlocks
import com.suhel.llamabro.demo.designsystem.patterns.chat.RecordingState
import com.suhel.llamabro.demo.designsystem.patterns.chat.ThinkLevel
import com.suhel.llamabro.demo.ui.shell.ChatListFormat
import com.suhel.llamabro.demo.voice.ReadAloud
import com.suhel.llamabro.demo.voice.Transcripts
import com.suhel.llamabro.hub.HfModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.scan
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.ZoneId
import java.util.Locale
import kotlin.math.roundToInt

/** The reply being written, ready to draw: its text parsed, its thoughts and how long it has thought. */
@Immutable
data class StreamingItem(
    val id: Long,
    val text: String,
    val blocks: MarkdownBlocks,
    val reasoning: String?,
    val thoughtSeconds: Int?,
    val thinking: Boolean,
)

/** What the message bar takes from the engine and the recorder: Think, a reply coming, hearing, talking, a take. */
private data class BarInputs(
    val think: ThinkLevel? = null,
    val busy: Boolean = false,
    val hears: Boolean = false,
    val talks: Boolean = false,
    val recording: TakeShown? = null,
    val dictation: DictationShown? = null,
    val micHint: Boolean = false,
    /** The draft's document waits for the embedder. */
    val needsEmbedder: Boolean = false,
)

/** The message bar's text and what is attached to it, apart from the list so typing never touches the messages. */
@Immutable
data class ComposerDraft(val text: String = "", val attachments: List<String> = emptyList(), val editing: Int? = null)

/**
 * The chat screen's state over a [ChatEngine.ChatHandle]. The message list, the streaming reply and the composer are
 * three separate states (the composer is snapshot state), so a token redraws one row and a keystroke only the bar.
 */
class ChatViewModel(
    val handle: ChatEngine.ChatHandle,
    /** How the rows are laid out, as the layout setting says (Settings › Layout can change it while a chat is open). */
    private val styles: Flow<MessageStyle>,
    private val saveImage: suspend (Uri) -> String,
    /** Deletes a draft's pictures (removed from the bar, or left with a draft nobody sent). */
    private val discardImages: suspend (List<String>) -> Unit,
    /** Decodes a draft picture's preview (it is called off the main thread); null when the file can't be read. */
    private val draftThumbnail: (String) -> ImageBitmap?,
    /** Whether a draft picture's file is still there; a restored draft drops the names whose file is gone. */
    private val draftPictureExists: (String) -> Boolean = { true },
    private val zone: ZoneId = ZoneId.systemDefault(),
    private val locale: Locale = Locale.getDefault(),
    private val clock: () -> Long = System::currentTimeMillis,
    /** The stored title of a chat (the chat list layout's header); empty until the chat exists. */
    titles: (Long) -> Flow<String?> = { emptyFlow() },
    /**
     * What outlives the process: the draft, what was chosen for a new chat ([newChatChoices]), and the id it gets with
     * its first message, so the screen restored after process death reopens that chat with the draft in the bar
     * ([chatIdToOpen]).
     */
    private val savedState: SavedStateHandle,
    /** The app's scope: work that must finish after this view model is gone (deleting a draft's pictures). */
    private val background: CoroutineScope,
    /** The chat's audio features (D76, D100, D140, D141); null where there is no microphone or speaker (most tests). */
    audio: ChatAudio? = null,
    /** Server mode: the model it serves, and stopping it (docs/design/server.md §3). */
    servingMode: ChatServing = ChatServing.None,
    /** A library document's whole text, for a source's surroundings; null once it is gone (docs/design/rag.md). */
    private val documentText: suspend (String) -> String? = { null },
    /** Reads and keeps the draft's document; null where none can be attached (most tests). */
    draftFiles: DraftFiles? = null,
) : ViewModel() {
    private val recorder: VoiceRecorder? = audio?.recorder

    /** Plays the chat's voice messages (D76). */
    val player: VoicePlayer = audio?.player ?: VoicePlayer.None

    // each message's parse, by id; rebuilt from the messages now listed on every emission, so it never outgrows the
    // chat
    private val parsed = HashMap<Long, Pair<String, MarkdownBlocks>>()

    private fun itemsFor(style: MessageStyle) =
        ChatItems(style, zone, locale, clock) { id, text ->
            parsed[id]?.takeIf { it.first == text }?.second ?: Markdown.parse(text).also { parsed[id] = text to it }
        }

    private val builders = MessageStyle.entries.associateWith(::itemsFor)

    // eagerly: the engine handle this view model owns runs for as long as the chat is open, with or without a screen
    private val eager = SharingStarted.Eagerly

    /** The rows of the list, without the reply that is still being written. */
    val rows: StateFlow<List<ChatItem>> =
        combine(
            handle.messages,
            handle.model,
            handle.name,
            styles.distinctUntilChanged(),
        ) { messages, model, name, style ->
            parsed.keys.retainAll(messages.mapTo(HashSet()) { it.id })
            val waiting =
                when (model) {
                    is ChatModelState.Downloading -> name
                    is ChatModelState.Missing -> model.name
                    is ChatModelState.DownloadFailed -> model.name
                    else -> null
                }
            builders.getValue(style).build(messages, waiting?.ifEmpty { null })
        }.stateIn(viewModelScope, eager, emptyList())

    /** The reply being written, or null. Its blocks keep the instances of finished ones between tokens. */
    val streaming: StateFlow<StreamingItem?> =
        handle.streaming
            .scan(null as Pair<StreamingReply, Markdown.Parsed>?) { previous, reply ->
                reply?.let { it to Markdown.parseKeeping(it.text, previous?.second) }
            }.map { current -> current?.let { (reply, parsed) -> streamingItem(reply, parsed) } }
            .stateIn(viewModelScope, eager, null)

    private fun streamingItem(reply: StreamingReply, parsed: Markdown.Parsed) =
        StreamingItem(
            id = reply.messageId,
            text = reply.text,
            blocks = parsed.blocks,
            reasoning = reply.reasoning,
            thoughtSeconds = reply.reasoningMillis?.let { (it / MILLIS_PER_SECOND).roundToInt() },
            thinking = reply.thinking,
        )

    val header: StateFlow<ChatHeader> =
        combine(handle.name, handle.model, ChatHeader::of).stateIn(viewModelScope, eager, ChatHeader("", null, null))

    /** The chat's title, for the chat list layout's header. */
    @OptIn(ExperimentalCoroutinesApi::class)
    val title: StateFlow<String> =
        handle.chatId
            .flatMapLatest {
                titles(it)
            }.map { it.orEmpty() }
            .stateIn(viewModelScope, eager, "")

    /** True while the model is loading from the phone's storage: the hairline under the top bar shows it. */
    val waking: StateFlow<Boolean> =
        combine(handle.model, handle.name) { model, name ->
            model is ChatModelState.Waking &&
                name.isNotEmpty()
        }.stateIn(viewModelScope, eager, false)

    /** How far the load has come, 0 to 1, while waking; null before the SDK's first report. */
    val wakeProgress: StateFlow<Float?> =
        handle.model
            .map { (it as? ChatModelState.Waking)?.progress }
            .stateIn(viewModelScope, eager, null)

    /** A chat whose model is gone from the phone can be read but not continued. */
    val readOnly: StateFlow<Boolean> =
        handle.model
            .map {
                it is ChatModelState.Missing
            }.stateIn(viewModelScope, eager, false)

    /** Whether the model can look at pictures (for the attach button's no-vision line). */
    val sees: StateFlow<Boolean> =
        handle.model
            .map {
                (it as? ChatModelState.Ready)?.sees ?: false
            }.stateIn(viewModelScope, eager, false)

    /** Whether the model takes voice messages (D76): the mic shows only then. */
    val hears: StateFlow<Boolean> =
        handle.model
            .map {
                (it as? ChatModelState.Ready)?.hears ?: false
            }.stateIn(viewModelScope, eager, false)

    /** Whether the model holds a spoken conversation (D100): the voice-mode button shows only then. */
    val talks: StateFlow<Boolean> =
        handle.model
            .map {
                (it as? ChatModelState.Ready)?.talks ?: false
            }.stateIn(viewModelScope, eager, false)

    /** Voice mode (D100): the full-screen view over the chat while it is open. */
    val voiceMode =
        VoiceModeHolder(viewModelScope, audio?.voiceModeStart, handle::voiceChat) { handle.messages.value.isNotEmpty() }

    /** The note the person closed; the line leaves it out (the engine's own limit is left as it is). */
    val notes = ClosedNotes()

    // the pictures of a send under way are the send's until it ends: whatever empties the bar meanwhile keeps them
    private val sending =
        Sending(inBar = { draft.value.attachments }, discard = { background.launch { discardImages(it) } })

    /** The plain line above the bar, for what the person just did that came to nothing. */
    val problem = ProblemLine()

    /** The document in the bar; null where none can be attached. */
    val document: DocumentDraft? =
        draftFiles?.let { DocumentDraft(it, savedState, viewModelScope, background, problem, handle::forgetFailure) }

    /** The line by the mic (D192). */
    val micHint = MicHint(audio?.micHint ?: flowOf(false), { audio?.onMicHintSeen?.invoke() }, background)

    // what came of the mic's last use is no longer news once it is used again
    private val micUsed = {
        micHint.micUsed()
        problem.clear()
    }

    /** The bar's dictation (D140); null without a microphone. */
    val dictation: DictationComposer? =
        audio?.dictationStart?.let { start ->
            DictationComposer(
                viewModelScope,
                hold = handle::holdModel,
                newDictation = start,
                language = audio.dictationLanguage,
                canDictate = {
                    hears.value && !handle.busy.value && voice?.take?.value == null && draft.value.editing == null
                },
                onText = { heard -> updateDraft { it.copy(text = Transcripts.insert(it.text, heard)) } },
                onUsed = micUsed,
                problem = problem::show,
            )
        }

    /** Reads replies aloud on a model that speaks (D141); null without a speaker. */
    val readAloud: ReadAloud? =
        audio?.speech?.let { out ->
            // in the app's scope, as dictation is: stop() in onCleared must still run and let the speaker and model go
            ReadAloud(background, handle::holdModel, audio.chosenVoice, out, problem = problem::show)
        }

    /** The reply being read aloud, or null (always null without a speaker). */
    val reading: StateFlow<Long?> = readAloud?.reading ?: MutableStateFlow(null)

    /** The bar's voice messages (D76); null without a microphone. */
    val voice: VoiceComposer? =
        recorder?.let { r ->
            VoiceComposer(
                r,
                handle,
                viewModelScope,
                canRecord = {
                    hears.value && draft.value.editing == null && dictation?.now == null &&
                        document?.reading != true && !handle.draftNeedsEmbedder.value
                },
                sending = sending,
                bar =
                    BarAttachments(
                        photos = { draft.value.attachments },
                        document = document,
                        onSend = { notes.close(null) },
                        onSent = { sent ->
                            updateDraft { it.copy(attachments = it.attachments - sent) }
                            problem.clear()
                            micHint.learnt()
                        },
                    ),
                onStart = micUsed,
                problem = problem::show,
            )
        }

    /**
     * The one limit line shown above the bar: the engine's, else the model's own: gone from the phone, or its
     * download stopped (a token, the network, the disk). A closed note is left out.
     */
    val limit: StateFlow<Limit?> =
        combine(
            handle.limit,
            handle.model,
            handle.name,
            notes.closed,
            voice?.limit ?: flowOf(null),
        ) { limit, model, name, closed, mic ->
            mic?.takeUnless { it == closed }
                ?: limit?.takeUnless { it == closed }
                ?: when (model) {
                    is ChatModelState.Missing -> Limits.modelGone(name.ifEmpty { model.name })
                    is ChatModelState.DownloadFailed -> Limits.forDownload(model.failure)
                    else -> null
                }
        }.stateIn(viewModelScope, eager, null)

    /** Everything the screen draws apart from the reply being written and the message bar, derived in one place. */
    val uiState: StateFlow<ChatScreenState> =
        combine(
            combine(header, title, waking, wakeProgress, ::ChatBar),
            rows,
            handle.busy,
            combine(readOnly, problem.shown, limit, ::ChatBottom),
        ) { bar, rows, busy, bottom ->
            ChatScreenState(bar, rows, busy, bottom)
        }.stateIn(
            viewModelScope,
            eager,
            ChatScreenState(
                ChatBar(ChatHeader("", null, null), "", false),
                emptyList(),
                false,
                ChatBottom(false, null, null),
            ),
        )

    /**
     * The draft is snapshot state, written in the keystroke's own call: the text field's value never waits on a
     * coroutine (a derived flow would hand the field an old value and lose or reorder typing). Each change is also
     * written to [savedState].
     */
    private val draft = mutableStateOf(restoredDraft())
    private val draftLock = Any()
    val composer: State<ComposerDraft> = draft

    /**
     * What the bar takes from the engine and the recorder, combined into one value and held as snapshot state: the one
     * bridge from those flows, so [composerState] is derived with the draft in the keystroke's own call.
     */
    private val barInputs = mutableStateOf(BarInputs())

    /**
     * What the design system's message bar draws, derived synchronously from the draft (no Think bulb: null).
     *
     * Built on each read rather than cached by `derivedStateOf`: [barInputs] is written from whichever thread its flows
     * emit on, and a `derivedStateOf` read on another thread can keep a stale value for good (F182). A read inside
     * composition still observes [draft] and [barInputs].
     */
    val composerState: State<ComposerState> =
        object : State<ComposerState> {
            override val value: ComposerState get() = composerStateNow()
        }

    private fun composerStateNow(): ComposerState {
        val d = draft.value
        val bar = barInputs.value
        val waits = document?.reading == true || bar.needsEmbedder
        return ComposerState(
            text = d.text,
            canAttach = d.editing == null,
            think = bar.think,
            busy = bar.busy,
            hasAttachment = d.attachments.isNotEmpty() || document?.shown?.value != null,
            canRecord = voice != null && bar.hears && d.editing == null && !waits,
            recording = bar.recording?.let(::recordingState),
            canTalk = voiceMode.available && bar.talks && d.editing == null,
            dictation = bar.dictation?.let(::dictationBar),
            micHint = bar.micHint,
            attachMenu = true,
            reading = waits,
        )
    }

    init {
        viewModelScope.launch {
            combine(
                combine(
                    handle.think.map { it?.level() },
                    handle.busy,
                    hears,
                    talks,
                    voice?.shown ?: flowOf(null),
                    ::BarInputs,
                ),
                dictation?.shown ?: flowOf(null),
                micHint.shown,
                handle.draftNeedsEmbedder,
            ) { inputs, dictating, hint, waits ->
                inputs.copy(dictation = dictating, micHint = hint, needsEmbedder = waits)
            }.collect { barInputs.value = it }
        }
        // a new chat's id, once its first message made it: the restored screen reopens it instead of a blank chat
        viewModelScope.launch { handle.chatId.collect { if (it != 0L) savedState[CHAT_ID_KEY] = it } }
        // until then, only the saved state holds what was chosen for it
        viewModelScope.launch {
            handle.newChatChoices.collect {
                savedState[NEW_CHAT_MODEL_KEY] = it.model?.toString()
                savedState[NEW_CHAT_LIBRARY_KEY] = it.useLibrary
            }
        }
    }

    val busy: StateFlow<Boolean> get() = handle.busy

    fun onText(text: String) = updateDraft { it.copy(text = text) }

    private fun restoredDraft(): ComposerDraft {
        val saved = savedState.get<ArrayList<String>>(DRAFT_IMAGES_KEY).orEmpty()
        val kept = saved.filter(draftPictureExists)
        if (kept.size != saved.size) {
            savedState[DRAFT_IMAGES_KEY] = ArrayList(kept)
            problem.show("A photo in your draft is gone.")
        }
        return ComposerDraft(
            text = savedState.get<String>(DRAFT_TEXT_KEY).orEmpty(),
            attachments = kept,
            editing = savedState.get<Int>(DRAFT_EDITING_KEY),
        )
    }

    /** Applies [change] to the draft atomically (two photo picks can finish together) and saves the result. */
    private fun updateDraft(change: (ComposerDraft) -> ComposerDraft): ComposerDraft =
        synchronized(draftLock) {
            val before = draft.value
            val after = change(before)
            if (after != before) {
                draft.value = after
                savedState[DRAFT_TEXT_KEY] = after.text
                savedState[DRAFT_IMAGES_KEY] = ArrayList(after.attachments)
                savedState[DRAFT_EDITING_KEY] = after.editing
            }
            before
        }

    /**
     * Sends the draft (or, while editing, replaces the message with it). The bar is emptied once the engine has taken
     * the message, or stored the edit; when it can't (a picture for a model that can't see, no model, a full disk) the
     * draft stays as it was.
     */
    fun send() {
        val d = draft.value
        if (document?.reading == true || handle.draftNeedsEmbedder.value) return
        if (d.text.isBlank() && d.attachments.isEmpty() && document?.shown?.value == null) return
        // what this send says is new, even when the person closed the same note before
        notes.close(null)
        // an edit keeps its message's own document
        val carried = document.takeIf { d.editing == null }
        sending.start(viewModelScope, d.attachments) {
            var taken = false
            try {
                taken =
                    if (d.editing == null) {
                        handle.send(d.text, d.attachments, document = carried?.carry())
                    } else {
                        handle.edit(d.editing, d.text)
                    }
                if (taken) {
                    // what was typed or picked meanwhile stays; what was sent goes
                    updateDraft {
                        val text = it.text.takeIf { typed -> typed != d.text }.orEmpty()
                        val editing = it.editing.takeIf { now -> now != d.editing }
                        it.copy(attachments = it.attachments - d.attachments, text = text, editing = editing)
                    }
                    problem.clear()
                }
            } catch (e: CancellationException) {
                throw e
            } catch (ignored: Exception) {
                // the database refused the message (its chat went meanwhile): the draft stays, and the bar says so
                problem.show("That message couldn't be sent.")
            } finally {
                carried?.ended(taken)
            }
        }
    }

    /** A starter chip fills the bar and sends. */
    fun sendStarter(text: String) {
        discardDropped(updateDraft { ComposerDraft(text = text) })
        document?.remove()
        send()
    }

    fun stop() = handle.stop()

    /** Opens the user message at [position] in the bar; sending replaces it and what followed (`edit`). */
    fun startEdit(position: Int) {
        val m = handle.messages.value.firstOrNull { it.position == position && it.kind == MessageKind.User } ?: return
        discardDropped(updateDraft { ComposerDraft(text = m.text, editing = position) })
        document?.remove()
    }

    /** Deletes the pictures of a draft ([before]) that a new one replaced, but not those a send under way carries. */
    private fun discardDropped(before: ComposerDraft) {
        val dropped = sending.notCarried(before.attachments - draft.value.attachments.toSet())
        // on the app's scope: closing the chat must not leave the file behind
        if (dropped.isNotEmpty()) background.launch { discardImages(dropped) }
    }

    fun cancelEdit() {
        updateDraft { it.copy(text = "", editing = null) }
    }

    fun regenerate(position: Int) = handle.regenerate(position)

    /**
     * Tries again: the model's download if it stopped, else what the limit line is about ([RetryTarget]). Only a reply
     * is ever replaced: a draft that wasn't taken is sent, and a message that waits is answered.
     */
    fun retry() {
        if (handle.model.value is ChatModelState.DownloadFailed) return handle.retryDownload()
        when (handle.retryTarget()) {
            RetryTarget.Draft -> return if (voice?.take?.value != null) voice.send() else send()
            RetryTarget.Audio -> return handle.forgetFailure()
            RetryTarget.Held -> return handle.retryHeld()
            RetryTarget.Reply -> Unit
        }
        val last = handle.messages.value.lastOrNull() ?: return
        // a failed reply is replaced; a question nobody answered is asked again
        handle.regenerate(if (last.kind == MessageKind.Assistant) last.position else last.position + 1)
    }

    fun setThink(level: ThinkLevel) = handle.setThink(level.think())

    /** The library in this chat: "Use my library" and the source sheet (docs/design/rag.md). */
    val library = ChatLibraryHolder(handle, documentText, viewModelScope)

    /** Server mode from the chat: the switcher's question and the serving line's Stop serving. */
    val serving: ChatServingActions = ChatServingActions(servingMode, handle, ::retry, background)

    /** Reads the picked document into the bar; never while a message is edited. */
    fun attachDocument(uri: Uri) {
        if (draft.value.editing == null) document?.attach(uri)
    }

    /** Saves the picked photo (downscaled) and attaches it; at most four. */
    fun attach(uri: Uri) = attachWith { saveImage(uri) }

    internal fun attachWith(save: suspend () -> String) {
        if (draft.value.attachments.size >= ChatEngine.MAX_IMAGES || draft.value.editing != null) return
        // saved on the app's scope: a chat closed during the save deletes the picture rather than lose it
        // undispatched: a save that needs no wait attaches at once, as the person picked it
        val saving = background.async(start = CoroutineStart.UNDISPATCHED) { runCatching { save() } }
        viewModelScope.launch {
            val saved =
                try {
                    saving.await()
                } catch (e: CancellationException) {
                    background.launch { saving.await().onSuccess { discardImages(listOf(it)) } }
                    throw e
                }
            val name =
                saved.getOrElse {
                    if (it is CancellationException) throw it
                    problem.show("That photo couldn't be opened.")
                    return@launch
                }
            // two picks can race past the limit: the draft decides, atomically, whether this one fits
            val before =
                updateDraft {
                    if (it.canTakePhoto()) {
                        it.copy(
                            attachments = it.attachments + name,
                        )
                    } else {
                        it
                    }
                }
            if (before.canTakePhoto()) problem.clear() else background.launch { discardImages(listOf(name)) }
        }
    }

    private fun ComposerDraft.canTakePhoto() = attachments.size < ChatEngine.MAX_IMAGES && editing == null

    /** A draft picture's 64 dp preview. */
    suspend fun thumbnail(name: String): ImageBitmap? =
        withContext(Dispatchers.IO) { runCatching { draftThumbnail(name) }.getOrNull() }

    fun removeAttachment(name: String) {
        discardDropped(updateDraft { it.copy(attachments = it.attachments - name) })
    }

    /** The first 600 characters of the reply at [position], for the share card. */
    fun shareText(position: Int): String? =
        handle.messages.value
            .firstOrNull {
                it.position == position && it.kind == MessageKind.Assistant
            }?.let { ShareText.cut(it.text) }

    /** The name of the model that wrote the reply at [position], which a mid-chat switch may have changed. */
    fun shareModelName(position: Int): String? =
        handle.messages.value
            .firstOrNull {
                it.position == position
            }?.modelKey
            ?.let(ChatListFormat::modelName)

    fun shareSpeed(position: Int): String? =
        handle.messages.value
            .firstOrNull { it.position == position }
            ?.let { ChatItems.speed(it.wordsPerSecond) }

    override fun onCleared() {
        // the chat is gone: its engine handle ends, and pictures attached to a draft nobody sent are deleted, with a
        // recording nobody sent; a send under way keeps its pictures, and deletes those it didn't store when it ends,
        // and lets its recording go if it was stored
        val left = sending.notCarried(draft.value.attachments, closing = true)
        document?.close()
        voiceMode.close()
        dictation?.discard()
        readAloud?.stop()
        handle.close()
        player.release()
        if (left.isNotEmpty()) background.launch { discardImages(left) }
        recorder?.let { r ->
            background.launch {
                r.stop() // at once: the microphone must not wait for a send
                sending.join()
                r.discard()
            }
        }
    }

    companion object {
        /** The bar's view of a recording: its levels and time, whether the limit is near, whether it is settling. */
        fun recordingState(shown: TakeShown): RecordingState {
            val take = shown.take
            return RecordingState(
                take.levels,
                clipLength(take.millis),
                live = take.live,
                nearEnd = take.millis >= VoiceRecorder.LIMIT_MILLIS - VoiceRecorder.NEAR_END_MILLIS,
                settling = shown.settling,
            )
        }

        /** The bar's view of a dictation (D140): its words, levels and time, and its stage. */
        fun dictationBar(shown: DictationShown): DictationBar =
            DictationBar(
                text = shown.dictation.text,
                levels = shown.dictation.levels,
                elapsed = clipLength(shown.dictation.millis),
                listening = shown.dictation.listening,
                preparing = shown.preparing,
            )

        /** The chat route's own argument name, so in a back-stack entry the saved id overrides the route's 0. */
        const val CHAT_ID_KEY = "chatId"
        private const val NEW_CHAT_MODEL_KEY = "newChat.model"
        private const val NEW_CHAT_LIBRARY_KEY = "newChat.library"
        private const val DRAFT_TEXT_KEY = "draft.text"
        private const val DRAFT_IMAGES_KEY = "draft.images"
        private const val DRAFT_EDITING_KEY = "draft.editing"

        /** The chat to open: the one a new chat became before the process died, else the route's [routeId]. */
        fun chatIdToOpen(savedState: SavedStateHandle, routeId: Long): Long =
            savedState.get<Long>(CHAT_ID_KEY)?.takeIf { it != 0L } ?: routeId

        /** What a new chat starts with: what was chosen before the process died, else the route's [startModel]. */
        fun newChatChoices(savedState: SavedStateHandle, startModel: HfModel?): NewChatChoices =
            NewChatChoices(
                savedState
                    .get<String>(NEW_CHAT_MODEL_KEY)
                    ?.let { runCatching { HfModel.parse(it) }.getOrNull() }
                    ?: startModel,
                savedState.get<Boolean>(NEW_CHAT_LIBRARY_KEY) == true,
            )
    }
}
