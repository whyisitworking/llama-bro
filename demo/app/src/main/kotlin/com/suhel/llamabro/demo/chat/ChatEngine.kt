package com.suhel.llamabro.demo.chat

import androidx.tracing.trace
import com.suhel.llamabro.Model
import com.suhel.llamabro.ModelInfo
import com.suhel.llamabro.chat.ChatEvent
import com.suhel.llamabro.chat.Content
import com.suhel.llamabro.chat.Message
import com.suhel.llamabro.chat.RequestOptions
import com.suhel.llamabro.chat.Sampling
import com.suhel.llamabro.conversation
import com.suhel.llamabro.conversation.Conversation
import com.suhel.llamabro.demo.data.ChatRepository
import com.suhel.llamabro.demo.data.MessageChange
import com.suhel.llamabro.demo.data.MessageKind
import com.suhel.llamabro.demo.data.MessageState
import com.suhel.llamabro.demo.data.ModelSenses
import com.suhel.llamabro.demo.data.NewMessage
import com.suhel.llamabro.demo.data.NewVoice
import com.suhel.llamabro.demo.data.SettingsRepository
import com.suhel.llamabro.demo.data.StoredMessage
import com.suhel.llamabro.demo.data.StoredVoice
import com.suhel.llamabro.demo.data.db.MessageDocument
import com.suhel.llamabro.demo.data.modelForNewChat
import com.suhel.llamabro.demo.data.settings.CardSampling
import com.suhel.llamabro.demo.data.settings.Knobs
import com.suhel.llamabro.demo.models.Catalog
import com.suhel.llamabro.demo.models.LibraryModel
import com.suhel.llamabro.demo.models.ModelRepository
import com.suhel.llamabro.demo.models.Names
import com.suhel.llamabro.hub.HfModel
import com.suhel.llamabro.rag.SearchArgs
import com.suhel.llamabro.typed.TypedTool
import com.suhel.llamabro.typed.tool
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import kotlin.coroutines.ContinuationInterceptor

/**
 * How a turn asks: its Think [level] (null for a model that can't think), its [sampling] with the reply's length limit
 * (D60), and whether it [continues] the cut reply that ends the conversation instead of answering a new message.
 */
data class TurnOptions(
    val level: Think? = null,
    val sampling: Sampling = Sampling.Default,
    val continues: Boolean = false,
)

/**
 * How a turn reaches the model: the conversation, the message's text, its pictures and voice message, and the turn's
 * options.
 */
typealias Streamer = (Conversation, String, Array<Content>, TurnOptions) -> Flow<ChatEvent>

/**
 * What a turn streams: the SDK conversation, with the Think level and the sampling applied. A continue resends the
 * history, whose last message is the cut reply: llama-server then continues that message, its thinking or its answer,
 * instead of starting a new one (`prefill_assistant`, on by default). Journeys wrap it to hold a reply.
 */
internal fun sdkStream(
    convo: Conversation,
    text: String,
    media: Array<Content>,
    options: TurnOptions,
): Flow<ChatEvent> {
    val configure: RequestOptions.Builder.() -> Unit = {
        options.level?.let { level -> reasoning { Thinking.configure(level, this) } }
        sampling = options.sampling
    }
    return if (options.continues) convo.resume(configure) else convo.send(text, *media, options = configure)
}

/** The reply being written right now. It is not in [ChatHandle.messages] until the row changes state. */
data class StreamingReply(
    val messageId: Long,
    val text: String,
    val reasoning: String?,
    /** Set once the model has answered after thinking: how long the thinking took. */
    val reasoningMillis: Long?,
    val thinking: Boolean,
)

/** The draft as a message, so that its prompt is counted as it will be sent: the last, and not stored. */
private fun draftMessage(text: String, images: List<String>, voice: NewVoice?, document: MessageDocument?) =
    StoredMessage(
        id = 0,
        chatId = 0,
        position = Int.MAX_VALUE,
        kind = MessageKind.User,
        text = text,
        reasoning = null,
        reasoningMillis = null,
        // pictures and a recording are only counted here, never read
        images = images.map(::File),
        modelKey = null,
        sentAt = 0,
        wordsPerSecond = null,
        state = MessageState.Held,
        failure = null,
        voice = voice?.let { StoredVoice(File(it.name), it.millis, it.levels) },
        document = document,
    )

/** What asks again after a cut: an edit's new [message], or the question to [askAgain], by id (a regenerate). */
private class Rewrite(val message: NewMessage? = null, val askAgain: Long? = null)

private fun StoredMessage.isUserBefore(position: Int) = this.position < position && kind == MessageKind.User

/**
 * The chat voice mode talks in (D100): its model, the model's name, and [append], which stores a row and returns its
 * id. A new chat is created with the first row (D220), so voice mode closed with nothing said leaves none.
 */
class VoiceChat(val key: HfModel, val name: String, val append: suspend (NewMessage) -> Long)

/**
 * What the person chose in a new chat before its first message: its [model] (null: the one for new chats) and "Use my
 * library". The screen saves it, since the chat that would keep it doesn't exist yet (D220).
 */
data class NewChatChoices(val model: HfModel? = null, val useLibrary: Boolean = false)

/**
 * Drives chats through the SDK's `Conversation`. Room is the source of truth: a conversation is rebuilt from stored
 * messages after an edit, a regenerate, a switch or a reopen, and reused for a plain send so the server's prompt
 * cache keeps hitting. One instance per app; [open] gives a handle per chat.
 */
class ChatEngine(
    private val chats: ChatRepository,
    private val host: ModelHost,
    private val models: ModelRepository,
    private val settings: SettingsRepository,
    private val clock: () -> Long,
    private val scope: CoroutineScope,
    private val frameMillis: Long = 16,
    private val writeMillis: Long = 250,
    /** How a turn reaches the model; tests replace it to script timing. */
    private val streamer: Streamer = ::sdkStream,
    /**
     * Awaited before every turn: the app's recovery of replies a dead process left streaming, so it can never mark a
     * reply this process has just started as stopped.
     */
    private val beforeTurn: suspend () -> Unit = {},
    /**
     * A model's card values (D60), at once: the catalog's; the app adds the hub's for other models once looked up
     * ([SamplingStore.card], which never holds a turn).
     */
    private val card: (HfModel) -> CardSampling? = { Catalog.byRepo(it.repo)?.sampling },
    /**
     * What a model on the phone can do, read from its header before it loads (D155); null when it can't be told. The
     * app reads the hub's; tests answer for it.
     */
    private val readSenses: suspend (HfModel) -> ModelSenses? = { null },
    /**
     * The model server mode serves, if any (docs/design/server.md §3): a turn on it shares the load whatever its
     * config, and the model is not freed while it is served.
     */
    private val served: StateFlow<HfModel?> = MutableStateFlow(null),
    /** The person's library, which a chat answers from when its "Use my library" is on; null in apps without one. */
    private val chatLibrary: ChatLibrary? = null,
    /** The chats' attached documents; null where none can be attached (most tests). */
    private val documents: ChatDocuments? = null,
    /** Whether a loaded model calls tools: the search tool then, else the passages in the turn. Tests answer for it. */
    private val callsTools: (ModelInfo) -> Boolean = { callsTools(it.templateCaps) },
    /**
     * Asks the model for a chat's title (D220); null writes none, as in tests whose scripted replies are the chat's.
     */
    askTitle: TitleAsker? = null,
    /** Whether a model is asked for titles at all, by what its load says of it (F206). */
    writesTitles: (ModelInfo) -> Boolean = ChatTitle::isWrittenBy,
) {
    private val leases = ModelLeases(host, settings) { served.value }

    /** Stores each model's header senses once it is on the phone, for every chat (D155). */
    private val sensesReader = SensesReader(settings, readSenses)
    private val activeTurns get() = leases.activeTurns
    private val titles = ChatTitles(chats, host, askTitle, writesTitles, activeTurns, served, scope)

    /**
     * A reply is being loaded for or written, in any chat: the model can't be unloaded now, and a reply that goes on
     * in the background keeps the app alive while it does (D59).
     */
    val replying: StateFlow<Boolean> =
        activeTurns.map { it > 0 }.stateIn(scope, SharingStarted.Eagerly, false)

    /**
     * A hold on [key]'s model (shown as [name]) for an audio feature, loaded with [slots] (two while voice mode
     * captions what the person says, D99; one otherwise, through [ChatHandle.holdModel]), or null when it didn't load:
     * [limit] then says why. The hold counts as a turn until [ModelHold.release]: the model isn't freed under it, and
     * the app stays alive while it runs (D59).
     */
    suspend fun holdModel(key: HfModel, name: String, slots: Int, limit: MutableStateFlow<Limit?>): ModelHold? =
        leases.hold(key, name, slots, limit)

    /**
     * Releases the loaded model unless a turn is loading it or streaming from it, or it is served (the app went to the
     * background); the next send loads it again. True when it was released.
     */
    suspend fun releaseModelIfIdle(): Boolean = host.release { activeTurns.value > 0 || served.value != null }

    /** The system prompt from Settings › Instructions as it is now, or null when there are none. */
    private suspend fun systemPrompt(): String? =
        settings.settings.first().let { Instructions.system(it.instructionsAbout, it.instructionsStyle) }

    /** A turn at [level]: sampling from the chat, the model and the card, and the reply's length limit (D60). */
    private suspend fun turnOptions(id: Long, key: HfModel, level: Think?, continues: Boolean): TurnOptions {
        val layers =
            SamplingLayers(
                card = card(key),
                model = settings.modelSampling.first()[key.toString()] ?: Knobs.None,
                chat = chats.sampling(id).first(),
            )
        val thinks = Thinking.thinks(level)
        val length = settings.settings.first().replyLength
        return TurnOptions(level, layers.sampling(thinks, Thinking.replyTokens(level, length)), continues)
    }

    private val files = MessageFiles(chats, documents)

    /** The chats open now: each registers when opened and leaves when closed. */
    private val open: MutableSet<ChatHandle> = ConcurrentHashMap.newKeySet()

    /**
     * [chatId] 0 is a new chat, and so is a [chatId] whose chat is gone (a restored screen can name one): it is created
     * with its first message, with what [choices] says (a model card's "Chat with", or what the screen saved). Until
     * then nothing is stored, so a new chat left without a message leaves none behind. A chat that exists ignores
     * [choices].
     */
    fun open(chatId: Long, choices: NewChatChoices = NewChatChoices()): ChatHandle =
        ChatHandle(chatId, choices).also { open += it }

    /** As above, for a new chat on [startModel]. */
    fun open(chatId: Long, startModel: HfModel): ChatHandle = open(chatId, NewChatChoices(startModel))

    /**
     * The handle that answers a message [sender] stored in [chatId]: itself, or, once its screen is left, the chat's
     * new one if it is open again, which may have looked for held messages before this one was stored.
     */
    private fun answererOf(chatId: Long, sender: ChatHandle): ChatHandle? =
        if (sender in open) sender else open.firstOrNull { it.chatId.value == chatId }

    /**
     * Stops every reply under way, keeping what arrived, as Stop would: the reply notification's Stop, and Android's
     * limit on how long a reply may run in the background (D59).
     */
    fun stopAllReplies() = open.forEach { it.stop() }

    /**
     * Deletes [chatId] from outside its screen (the drawer), on the app's scope so leaving the screen doesn't stop it:
     * a reply streaming into it is stopped first, and no other held message of it is answered after, since a reply
     * reads the chat's pictures and recordings from their files until it ends (D87). Its title is stopped too.
     */
    fun delete(chatId: Long): Job =
        scope.launch {
            open.filter { it.chatId.value == chatId }.forEach { it.stopAndWait(forDelete = true) }
            titles.forget(chatId)
            chats.delete(chatId)
        }

    // the chat's facade, as Conversation is the SDK's: each public function is one thing the chat screen does
    @Suppress("TooManyFunctions")
    @OptIn(ExperimentalCoroutinesApi::class)
    inner class ChatHandle internal constructor(initialChatId: Long, choices: NewChatChoices) {
        /**
         * One thread at a time for everything this handle runs: [running], [conversation] and [conversationKey] are
         * plain fields, read and written only on it, so a turn, a stop and an edit never see each other half done.
         */
        private val confined: CoroutineDispatcher =
            (scope.coroutineContext[ContinuationInterceptor] as? CoroutineDispatcher ?: Dispatchers.Default)
                .limitedParallelism(1)

        /**
         * Everything this handle runs lives in its own scope, under the engine's: [close] ends it, so a chat that was
         * left stops observing the database, stops pumping held messages and stops its reply (which is saved as
         * stopped).
         */
        private val hs = CoroutineScope(scope.coroutineContext + SupervisorJob(scope.coroutineContext[Job]) + confined)

        /** Ends this handle. Call once, when the chat screen is gone. */
        fun close() {
            open -= this
            hs.cancel()
        }

        // engine's own source: a new chat gets its id with its first message; a chat that is gone loses its own
        private val _chatId = MutableStateFlow(initialChatId)
        val chatId: StateFlow<Long> = _chatId.asStateFlow()

        val messages: StateFlow<List<StoredMessage>> =
            _chatId
                .flatMapLatest { if (it == 0L) emptyFlow() else chats.messages(it) }
                .stateIn(hs, SharingStarted.Eagerly, emptyList())

        // engine's own source: the turn writes the reply as it streams
        private val _streaming = MutableStateFlow<StreamingReply?>(null)
        val streaming: StateFlow<StreamingReply?> = _streaming.asStateFlow()

        // engine's own source: the turn marks itself under way
        private val _busy = MutableStateFlow(false)
        val busy: StateFlow<Boolean> = _busy.asStateFlow()

        // engine's own source: the turn's refusals and failures
        private val _limit = MutableStateFlow<Limit?>(null)
        val limit: StateFlow<Limit?> = _limit.asStateFlow()

        // the engine's own source: written by the lookup, the first send and a switch
        private val choice = MutableStateFlow<ModelChoice>(ModelChoice.Unknown)
        private val library: StateFlow<List<LibraryModel>?> =
            models.library.stateIn(hs, SharingStarted.Eagerly, null)

        /** What the chat shows of its model. */
        private val chosen = ChosenModel(choice, library, host, models, settings, hs)

        /** The model this chat uses (null until it is known), for the switcher's check mark. */
        val current: StateFlow<HfModel?> get() = chosen.current

        /** The model's name for the header ([ChosenModel.name]). */
        val name: StateFlow<String> get() = chosen.name

        val model: StateFlow<ChatModelState> get() = chosen.model

        // user input: the Think level chosen; it outlives a switch to a model that can't think and back
        private val thinkLevel = MutableStateFlow(Think.Off)

        /**
         * The Think chip: the level chosen, or null when the model can't think. Shown from the header before a load,
         * corrected by the load (D155). A turn never reads it ([levelFor]).
         */
        val think: StateFlow<Think?> =
            combine(chosen.senses.map { it.thinks }, thinkLevel) { can, level -> if (can) level else null }
                .stateIn(hs, SharingStarted.Eagerly, null)

        /** The chat's use of the library: its "Use my library", and what a turn gets from it. */
        private val libraryUse = ChatLibraryUse(chats, chatLibrary, callsTools, choices.useLibrary)

        private val replies = ReplyWriter(chats, _streaming, libraryUse.found, clock, frameMillis, writeMillis)

        // user input: the model a new chat was opened on or switched to; null while it is the one for new chats
        private val newChatModel = MutableStateFlow(choices.model)

        /** What was chosen for a new chat so far, for the screen to save. */
        val newChatChoices: Flow<NewChatChoices> = combine(newChatModel, libraryUse.pending, ::NewChatChoices)

        /**
         * "Use my library" (docs/design/rag.md): on or off, saved per chat; null while it isn't offered, with no
         * library or no document in it. A turn reads it from the chat's row, not from here.
         */
        val useLibrary: StateFlow<Boolean?> =
            libraryUse.offered(_chatId).stateIn(hs, SharingStarted.Eagerly, null)

        /** Held by the pump for its whole loop, by a continue, and by a rewrite ([rewriting]). */
        private val turn = Mutex()

        /** The turn under way, load and reply both; volatile only because [stop] cancels it from the UI's thread. */
        @Volatile private var running: Job? = null
        private var conversation: Conversation? = null

        /** What [conversation] was made for: a turn asking with anything else builds a new one ([MadeFor]). */
        private var conversationMadeFor: MadeFor? = null

        // ---- the user's actions -------------------------------------------------------------------------

        /**
         * Whether the message was taken: false while a reply is coming, for an empty message, when the chat has no
         * model at all, and for pictures or a [voice] message sent to a model that can't see or hear them (the limit
         * line says so). The caller keeps the draft when this is false.
         * A taken message is stored as held and answered as soon as its model is on the phone, which loads it. One with
         * a document is taken as any other, unless its model is loaded: then the document is decided first. One sent
         * while an edit, a regenerate or a switch is under way waits for it ([rewrites]), so an edit's cut never takes
         * it away and a switch's model answers it after its divider.
         */
        suspend fun send(
            text: String,
            images: List<String> = emptyList(),
            voice: NewVoice? = null,
            document: MessageDocument? = null,
        ): Boolean = withContext(confined) { take(text, images, voice, document) }

        private suspend fun take(
            text: String,
            images: List<String>,
            voice: NewVoice?,
            document: MessageDocument?,
        ): Boolean {
            val names = images.take(MAX_IMAGES)
            val empty = text.isBlank() && names.isEmpty() && voice == null && document == null
            val draft = draftMessage(text.trim(), names, voice, document)
            var sent = document
            var decidedFor: HfModel?
            do {
                afterRewrites()
                if (empty || !canTake() || !hasModelFor(names.isNotEmpty(), voice != null)) return false
                decidedFor = choice.value.key
                // deciding takes time: a switch or a rewrite meanwhile has it decided again
                if (document != null) sent = decided(draft, decidedFor) ?: return false
            } while (rewrites.value > 0 || choice.value.key != decidedFor)
            if (!canTake()) return false
            _limit.value = DocumentLimits.searched().takeIf { sent?.whole == false }
            stopped = null
            store(text.trim(), names, voice, sent)
            return true
        }

        private suspend fun afterRewrites() {
            if (rewrites.value == 0) return
            rewrites.first { it == 0 }
            // the rewrite's pump took the turn before the count fell ([rewriting]): what the rewrite left held is
            // answered first, so this message lands after its reply, not between the two (F188)
            turn.withLock { }
        }

        /**
         * The [draft]'s document with whether [key]'s model reads it whole; as it is unless that model is loaded, to be
         * decided before it is answered, so no draft waits in the bar for a load. Null when the draft can't be sent:
         * the limit line says why, and [failure] that it was the draft's.
         */
        private suspend fun decided(draft: StoredMessage, key: HfModel?): MessageDocument? {
            val documents = checkNotNull(documents) { "no documents here" }
            val document = checkNotNull(draft.document)
            if (key == null || !isLoaded(key) || models.library.first().none { it.key == key }) return document
            _limit.value = null
            val hold = holdUncancelled { holdModel(key, Names.of(key), 1, _limit) }
            val fit =
                try {
                    hold?.let { documents.fit(turnOn(it.model, key, rows()), draft, documents.text(document, true)) }
                } finally {
                    hold?.release()
                }
            fit?.let(DocumentLimits::of)?.let { _limit.value = it }
            if (fit == DocumentFit.Whole || fit == DocumentFit.Searched) {
                return document.copy(whole = fit == DocumentFit.Whole)
            }
            failure.isAbout(RetryTarget.Draft)
            return null
        }

        private fun isLoaded(key: HfModel): Boolean = (host.state.value as? HostState.Ready)?.key == key

        private suspend fun turnOn(model: Model, key: HfModel, rows: List<StoredMessage>): DocumentTurn {
            val level = levelFor(key, model.info)
            val length = settings.settings.first().replyLength
            val reply = Thinking.replyTokens(level, length) ?: Thinking.replyTokens(level)
            return DocumentTurn(model, rows, systemPrompt(), reply)
        }

        private suspend fun rows(): List<StoredMessage> =
            _chatId.value
                .takeIf { it != 0L }
                ?.let { chats.messages(it).first() }
                .orEmpty()

        /** What the limit line is about, when it isn't a message of the chat's. */
        private val failure = FailureLine(_limit, hs)

        /** The draft's document waits for the embedder ([FailureLine.draftNeedsEmbedder]). */
        val draftNeedsEmbedder: StateFlow<Boolean> get() = failure.draftNeedsEmbedder

        /** What Try again is for now. */
        fun retryTarget(): RetryTarget = failure.target(messages.value)

        /** Answers the messages that wait, the one whose turn was stopped too; nothing of the chat is cut. */
        fun retryHeld() {
            hs.launch {
                documents?.tryAgain(rows())
                _limit.value = null
                stopped = null
                pump()
            }
        }

        /** The draft's document changed, or an audio feature's line was answered: a line about either goes. */
        fun forgetFailure() = failure.forget()

        /**
         * Whether a model will answer a message with [pictures] or a [voice] message: false when the chat has none, or
         * when it can't see or hear it (the limit line says so). A switch while the answer is looked up is asked too:
         * its model is the one that answers.
         */
        private suspend fun hasModelFor(pictures: Boolean, voice: Boolean): Boolean {
            var key = modelKey() ?: return false
            while (!refuses(key, pictures, voice)) {
                val answering = modelKey()
                if (answering == key) return true
                key = answering ?: return false
            }
            return false
        }

        /** The chat's model, looked up again when none was chosen: one may have been got meanwhile. */
        private suspend fun modelKey(): HfModel? {
            lookup.join()
            return choice.value.key ?: initialModelKey()?.also { choice.value = ModelChoice.Chosen(it) }
        }

        /**
         * A message can be taken now: no reply is coming, the chat isn't being deleted from the drawer (its rows would
         * point at a chat that is gone).
         */
        private fun canTake(): Boolean = !_busy.value && !deleting

        /** Whether [key]'s model refuses the message's [pictures] or [voice] message; the limit line then says why. */
        private suspend fun refuses(key: HfModel, pictures: Boolean, voice: Boolean): Boolean {
            _limit.value = chosen.refusalBy(key, pictures, voice) ?: return false
            return true
        }

        /**
         * Stores a taken message as held, its pictures moved out of the draft, and answers what is held. A picture no
         * longer in the draft fails the send, storing nothing: the row would name a file that is gone or another's.
         */
        private suspend fun store(text: String, names: List<String>, voice: NewVoice?, document: MessageDocument?) {
            // one unit, whatever happens to the caller: a stored row may resume as cancelled, and its pictures must
            // then stay where the row names them
            withContext(NonCancellable) {
                val message = heldMessage(text, names, clock(), voice, document)
                files.storing(message) { append(message) }
                answererOf(_chatId.value, this@ChatHandle)?.pump()
            }
        }

        /** Stops the turn, whether the model is still waking (the message stays held) or the reply is streaming. */
        fun stop() {
            val current = running ?: return
            stopped = answering
            current.cancel()
        }

        /** The held message [pump]'s turn answers, by id, while that turn is [running]. */
        @Volatile private var answering: Long? = null

        /**
         * The message whose turn was stopped, by id, until the person sends or rewrites the chat: [pump] skips it and
         * answers every other held message as before. Without it a pump asked for meanwhile (a send's and a library
         * change's for one held message, the second queued behind the first's turn; or a library change after the
         * Stop) starts the stopped message's turn again. Set from any thread by [stop]; cleared on [confined].
         */
        @Volatile private var stopped: Long? = null

        /** Asks again from [position]. */
        fun regenerate(position: Int) {
            // with no user message before this reply there is nothing to ask again
            rewriteFrom(position) { rows ->
                rows.lastOrNull { it.isUserBefore(position) }?.let { Rewrite(askAgain = it.id) }
            }
        }

        fun edit(position: Int, text: String) {
            if (text.isBlank()) return
            rewriteFrom(position) { rows ->
                rows.firstOrNull { it.position == position }?.let { old ->
                    // its document's text is read again in full, and whether it goes whole stays as decided
                    Rewrite(heldMessage(text.trim(), old.images.map { it.name }, clock(), document = old.document))
                }
            }
        }

        fun switchModel(key: HfModel) {
            rewriting {
                lookup.join()
                if (deleting) return@rewriting false
                // an empty chat has no model to switch from: choosing one just sets it, with no divider, and a new one
                // is still not created (D220)
                val switching = isSwitch(messages.value)
                // the in-memory model changes first, so a message sent right after is answered by the new one, and
                // creates a new chat on it
                invalidate()
                _limit.value = null
                choice.value = ModelChoice.Chosen(key)
                newChatModel.value = key
                // a first message being stored finishes first: the chat it makes is then moved to this model
                val id = creating.withLock { _chatId.value }
                if (id != 0L) {
                    if (switching) chats.append(id, switchNotice(key, Names.of(key), clock()))
                    chats.setModel(id, key.toString())
                }
                settings.setLastModel(key.toString())
                true
            }
        }

        fun setThink(level: Think) {
            thinkLevel.value = level
        }

        /**
         * Turns "Use my library" on or off: saved with the chat, or, for a new chat, kept until its first message
         * creates it with the choice. Under [creating], so a choice made while the chat is created isn't lost.
         */
        fun setUseLibrary(on: Boolean): Job =
            hs.launch {
                lookup.join()
                creating.withLock { libraryUse.set(_chatId.value, on) }
            }

        // ---- the engine ----------------------------------------------------------------------------------

        /**
         * Cuts the chat from [position] and asks again (an edit, a regenerate): stops the turn, then, in one
         * transaction, cuts, says "Switched to" again where the cut removed it ([modelToRestate]) and does what
         * [rewrite] makes of the rows before the cut (null: nothing to rewrite), and answers what is held.
         */
        private fun rewriteFrom(position: Int, rewrite: (List<StoredMessage>) -> Rewrite?) {
            rewriting {
                beforeTurn() // startup recovery changes rows and deletes files nothing names
                if (deleting) return@rewriting false
                _limit.value = null
                val id = _chatId.value.takeIf { it != 0L } ?: return@rewriting false
                val before = messages.value
                val change = rewrite(before) ?: return@rewriting false
                val switched = modelToRestate(before, position, choice.value.key)
                val notice = switched?.let { switchNotice(it, Names.of(it), clock()) }
                // a title made from the rows about to go must not be written after they are gone
                titles.forget(id)
                chats.rewriteFrom(id, position, listOfNotNull(notice, change.message), change.askAgain)
                invalidate()
                true
            }
        }

        /**
         * Rewrites (an edit, a regenerate, a switch) are under way; [pump] answers nothing while one is, and [send]
         * waits for none to be. Written on [confined] only.
         */
        private val rewrites = MutableStateFlow(0)

        /**
         * Runs [block], a change to the chat's rows or model, with no turn under way, then answers what is held when
         * [block] says it changed something. The turn is stopped, and [rewrites] keeps [pump] from starting the next
         * held message's turn meanwhile (and [send] waits): a pump whose stopped turn had made its
         * reply row would otherwise go on to the next one while [block] cuts it away. [block] then runs under [turn],
         * so no pump's turn can run beside it. A [block] that changed nothing leaves what is held as a Stop would, so
         * a Stop while the model wakes isn't undone by it.
         */
        private fun rewriting(block: suspend () -> Boolean) {
            hs.launch {
                rewrites.value++
                var changed = false
                try {
                    titles.holdBack {
                        stopAndWait()
                        changed = turn.withLock { block() }
                    }
                } finally {
                    // the pump is queued before the count falls, so it takes the turn ahead of a send that waited
                    // for the count: that send then waits for the pump's turn ([take], F188)
                    if (changed) {
                        stopped = null
                        pump()
                    }
                    rewrites.value--
                }
            }
        }

        private fun invalidate() {
            conversation = null
            conversationMadeFor = null
        }

        /**
         * Stops the turn and waits for it to end; on this handle's thread, so the engine may call it too. [forDelete]
         * also ends the answering of held messages for good ([deleting]), before the turn is cancelled.
         */
        internal suspend fun stopAndWait(forDelete: Boolean = false) =
            withContext(confined) {
                if (forDelete) deleting = true
                running?.cancel()
                running?.join()
            }

        /**
         * The chat is being deleted: [pump] answers nothing more, and the person's actions are refused. Written on
         * [confined] only.
         */
        private var deleting = false

        /** Answers every held user message in order, once, as soon as its model is on the phone. */
        private fun pump() {
            hs.launch { turn.withLock { nextHeld()?.let { first -> titles.holdBack { answerHeld(first) } } } }
        }

        /** The next message to answer; null when there is none or it can't be answered now. */
        private suspend fun nextHeld(): Held? {
            if (deleting || rewrites.value > 0) return null
            val id = _chatId.value.takeIf { it != 0L } ?: return null
            val key = choice.value.key?.takeIf { key -> library.value?.any { it.key == key } == true } ?: return null
            val rows = chats.messages(id).first()
            val next =
                rows.firstOrNull { it.kind == MessageKind.User && it.state == MessageState.Held && it.id != stopped }
                    ?: return null
            // before the chat's model loads: that takes far more memory than the search does
            if (documents?.interrupted(rows, next) == true) {
                _limit.value = DocumentLimits.notSearched()
                return null
            }
            return Held(id, key, next)
        }

        /** Answers the held messages one after another from [first], under [turn]. */
        private suspend fun answerHeld(first: Held) {
            var next: Held? = first
            while (next != null) {
                val held = next
                // the turn, load and reply both, is the one job [stop] cancels: it is [running] before the load starts,
                // so a Stop while the model wakes ends the turn (the message stays held, no reply row is made), and an
                // edit, a regenerate or a switch waits for the load as it waits for a reply
                // the chat may have started going, or a rewrite may have begun, while its rows were read;
                // nothing suspends from here until the turn is [running], where a rewrite's stop finds it
                if (deleting || rewrites.value > 0 || held.message.id == stopped) return
                var replied = false
                answering = held.message.id
                runAsCurrent { answer(held.chatId, held.key, held.message) { replied = true } }
                answering = null
                if (!replied) return
                next = nextHeld()
            }
        }

        /** Answers [user]; [onReply] runs once the reply row exists (the load worked and was not stopped). */
        private suspend fun answer(id: Long, key: HfModel, user: StoredMessage, onReply: () -> Unit) =
            leasedTurn(key) { loaded ->
                val hears = loaded.info.supportsAudio
                rememberSenses(settings, key, loaded.info)
                val attached = attached(loaded, key, user) ?: return@leasedTurn
                val rows = attached.rows
                // the library: the search tool on a model that calls tools, else the passages in the turn
                val notSearched: (Exception) -> Unit = { _limit.value = Limits.libraryNotSearched() }
                libraryUse.forTurn(id, loaded.info, user.text, attached.hits, notSearched) { library ->
                    val asked = libraryUse.ask(rows.first { it.id == user.id }, library)
                    val convo = conversationFor(loaded, key, rows, asked, hears, systemPrompt(), library.tool)
                    val replyId =
                        chats.append(id, replyStarted(key, clock()))
                    onReply()
                    // a model that can't hear gets a note for each voice message, and the line says so (D76)
                    if (!hears && rows.any { it.voice != null && it.position <= user.position }) {
                        _limit.value = Limits.cantHear(currentName())
                    }
                    val parts = (History.userMessage(asked, hears) as Message.User).content
                    val text = parts.filterIsInstance<Content.Text>().joinToString("") { it.text }
                    val media = parts.filterNot { it is Content.Text }.toTypedArray()
                    val report = loaded.loadReport
                    val draft = ReplyDraft(clock, report.device.label, contextSize = report.contextSize)
                    stream(
                        convo,
                        replyId,
                        user,
                        text,
                        media,
                        turnOptions(id, key, levelFor(key, loaded.info), continues = false),
                        draft,
                    )
                }
            }

        /** What [user]'s turn on [loaded] reads; null when a document refused it, and [user] then stays held. */
        private suspend fun attached(loaded: Model, key: HfModel, user: StoredMessage): Attached.Ready? {
            val rows = chats.messages(user.chatId).first()
            val documents = documents ?: return Attached.Ready(rows, emptyList(), null)
            val turn = turnOn(loaded, key, rows)
            val read = documents.attached(turn, user) { chats.update(user.id, MessageChange(documentWhole = it)) }
            return when (read) {
                is Attached.Ready -> {
                    read.also { it.note?.let { note -> _limit.value = note } }
                }

                is Attached.Refused -> {
                    _limit.value = read.limit
                    null
                }
            }
        }

        /**
         * One turn's frame, for an answer and a continue: counted and busy from before the load to its end, with
         * [block] run on the loaded model under a lease released when it ends; nothing runs when the load fails.
         */
        private suspend fun leasedTurn(key: HfModel, block: suspend (Model) -> Unit) {
            activeTurns.update { it + 1 }
            _busy.value = true
            var lease: ModelHost.Lease? = null
            try {
                beforeTurn()
                val held = leases.load(key, Names.of(key), _limit) ?: return
                lease = held
                block(held.model)
            } finally {
                lease?.release()
                _busy.value = false
                activeTurns.update { it - 1 }
            }
        }

        /**
         * Runs [block] as the turn [stop] cancels ([running]) and waits for it; a newer turn that took its place
         * meanwhile stays. It waits even when this handle closes: the stopped reply is still being saved, and [turn]
         * let go before that would have a send that waited for it refused as if a reply were coming.
         */
        private suspend fun runAsCurrent(block: suspend () -> Unit) {
            val job = hs.launch { block() }
            running = job
            withContext(NonCancellable) { job.join() }
            if (running === job) running = null
        }

        /**
         * The conversation for [user]'s turn: the one kept from the last turn while the model, its load, the system
         * prompt ([system], the instructions) and its tools are
         * the same, else a new one from [rows]. A turn with the library's search [tool] always gets a new one: the tool
         * is made for the turn, so its numbers start at [1] (D172).
         */
        @Suppress("LongParameterList") // the turn's model, rows and what it is asked with
        private fun conversationFor(
            loaded: Model,
            key: HfModel,
            rows: List<StoredMessage>,
            user: StoredMessage,
            hears: Boolean,
            system: String?,
            tool: TypedTool<SearchArgs, String>?,
        ): Conversation {
            val madeFor = MadeFor(key, loaded, system, tools = tool != null)
            conversation?.takeIf { tool == null && conversationMadeFor == madeFor }?.let { return it }
            val seen = seenBefore(rows, user)
            return loaded
                .conversation(system, History.forModel(seen, hears = hears)) {
                    if (tool != null) tool(tool)
                }.also {
                    conversation = it
                    conversationMadeFor = madeFor
                }
        }

        /**
         * Continues the cut reply at [position] (D60): the chat's last row, cut at its length limit, written by the
         * chat's model. The model reads the chat with that reply as its last message and goes on writing it, its
         * thinking or its answer; the new words join the same row, which may be cut again and continued again.
         */
        fun continueReply(position: Int) {
            hs.launch {
                turn.withLock {
                    // a rewrite under way is about to cut or switch the chat this would continue
                    if (deleting || rewrites.value > 0) return@withLock
                    val id = _chatId.value.takeIf { it != 0L } ?: return@withLock
                    val key = choice.value.key ?: return@withLock
                    val rows = chats.messages(id).first()
                    val reply = rows.lastOrNull()?.takeIf { it.position == position && canContinue(it, key) }
                    val user = rows.lastOrNull { it.kind == MessageKind.User && it.position < position }
                    if (reply == null || user == null) return@withLock
                    _limit.value = null
                    runAsCurrent { continueTurn(id, key, rows, reply, user) }
                }
            }
        }

        private suspend fun continueTurn(
            id: Long,
            key: HfModel,
            rows: List<StoredMessage>,
            reply: StoredMessage,
            user: StoredMessage,
        ) = leasedTurn(key) { loaded ->
            // the chat before the reply, then the reply as far as it got, its thinking with it
            val read = documents?.withTexts(rows) ?: rows
            val history =
                History.forModel(read, upTo = reply.position, hears = loaded.info.supportsAudio) +
                    Message.Assistant(content = reply.text, reasoning = reply.reasoning)
            // a one-off: kept, this conversation would hold the reply twice once the next message is sent
            invalidate()
            // the reply keeps the sources it has: a continue searches nothing
            libraryUse.found.clear()
            val convo = loaded.conversation(systemPrompt(), history)
            chats.update(reply.id, MessageChange(state = MessageState.Streaming))
            val draft =
                ReplyDraft(
                    clock,
                    loaded.loadReport.device.label,
                    ReplyDraft.Continued(reply.text, reply.reasoning, reply.reasoningMillis),
                    loaded.loadReport.contextSize,
                )
            stream(
                convo,
                reply.id,
                user,
                "",
                emptyArray(),
                turnOptions(id, key, levelFor(key, loaded.info), continues = true),
                draft,
            )
            invalidate()
        }

        private suspend fun stream(
            convo: Conversation,
            replyId: Long,
            user: StoredMessage,
            text: String,
            media: Array<Content>,
            options: TurnOptions,
            draft: ReplyDraft,
        ) {
            val ticker = hs.launch { replies.showAndSave(draft, replyId) }
            try {
                streamer(convo, text, media, options).collect { trace("ChatEngine.onDelta") { draft.accept(it) } }
                ticker.cancel()
                if (draft.filledContext) {
                    // no room to continue: it ends as a chat too long for the model, with its way out
                    val limit = Limits.contextExceeded(currentName())
                    replies.finish(replyId, user, draft.failed(limit.line))
                    _limit.value = limit
                    invalidate()
                } else {
                    replies.finish(replyId, user, draft.ended(MessageState.Done))
                    // still this turn's model: a switch changes it only once the turn has ended
                    choice.value.key?.let { titles.want(user.chatId, it) }
                }
            } catch (e: CancellationException) {
                ticker.cancel()
                withContext(NonCancellable) {
                    replies.finish(replyId, user, draft.ended(MessageState.Stopped))
                }
                invalidate()
                throw e
            } catch (
                @Suppress("TooGenericExceptionCaught") e: Exception,
            ) {
                ticker.cancel()
                val limit = Limits.forLoadFailure(currentName(), e)
                replies.finish(replyId, user, draft.failed(limit?.line ?: "That didn't work."))
                _limit.value = limit
                invalidate()
            }
        }

        // ---- helpers -------------------------------------------------------------------------------------

        private suspend fun initialModelKey(): HfModel? {
            val id = _chatId.value
            if (id == 0L) newChatModel.value?.let { return it }
            val stored = if (id != 0L) chats.modelKey(id) else settings.settings.first().modelForNewChat()
            return stored?.let { runCatching { HfModel.parse(it) }.getOrNull() }
        }

        /**
         * A hold on the chat's model for dictation (D140) or reading a reply aloud (D141), loaded as for a turn (one
         * slot), so a send after it finds the model as it was; null with no model chosen or when it didn't load,
         * [limit] then saying why.
         */
        suspend fun holdModel(): ModelHold? {
            val key = choice.value.key ?: return null
            return holdModel(key, Names.of(key), 1, _limit)
                .also { if (it == null) failure.isAbout(RetryTarget.Audio) }
        }

        /**
         * Voice mode's chat (D100): its model, the model's name, and where its turns are stored; null when no model is
         * known yet. A reply it finishes is titled as a written one's is.
         */
        suspend fun voiceChat(): VoiceChat? =
            withContext(confined) {
                val key = modelKey() ?: return@withContext null
                VoiceChat(key, Names.of(key)) { row ->
                    append(row).also {
                        if (row.kind == MessageKind.Assistant && row.state == MessageState.Done) {
                            titles.want(_chatId.value, key)
                        }
                    }
                }
            }

        /**
         * Held while a row is stored: two on [confined] still meet at the database's suspension, and the second must
         * find the chat the first made rather than make another.
         */
        private val creating = Mutex()

        /**
         * Stores [message] and returns its id, creating the chat with it when it is the first (D220): the one place a
         * chat is created. Not in the handle's scope, so voice mode can store the reply it stopped after [close]; and
         * one unit whatever happens to the caller, so a chat made is never made again. It fails on a chat being
         * deleted rather than write to one that is gone.
         */
        private suspend fun append(message: NewMessage): Long =
            withContext(confined + NonCancellable) {
                creating.withLock {
                    check(!deleting) { "the chat is being deleted" }
                    val id = _chatId.value
                    if (id != 0L) {
                        chats.append(id, message)
                    } else {
                        val key = checkNotNull(choice.value.key) { "a new chat has no model" }
                        val made = chats.createChat(key.toString(), message, libraryUse.pending.value)
                        _chatId.value = made.chatId
                        made.messageId
                    }
                }
            }

        /**
         * A turn's Think level, by the model it loaded rather than by [think]: a send right after the load can't race
         * the chip's flow, and a model whose load says it can't think gets no reasoning settings (D155).
         */
        private fun levelFor(key: HfModel, info: ModelInfo): Think? =
            thinkLevel.value.takeIf {
                Thinking.canThink(
                    info.chatTemplate,
                    info.templateCaps,
                    Catalog.byRepo(key.repo),
                )
            }

        private fun currentName(): String = choice.value.key?.let(Names::of) ?: "This model"

        /** Starts the model's download again after a failure; what had arrived is kept. */
        fun retryDownload() {
            choice.value.key?.let(models::get)
        }

        /** Starts the download of the embedder, which searching a long document needs. */
        fun getEmbedder() {
            models.get(Catalog.embedder.key)
        }

        /**
         * Looks up the chat and its model: a chat that is gone (the restored screen of one the upgrade to version 9
         * cleared out) becomes a new one, and keeps its draft. What stores a row waits for it, also once [close] has
         * ended this handle's scope, so it runs on the engine's: a send goes on after Back.
         *
         * This and the init block are last in the class: every field above is set before their coroutines start on the
         * handle's other threads, so none of them reads a field before its initialiser runs, or has its write undone
         * by one.
         */
        private val lookup: Job =
            scope.launch(confined) {
                val id = _chatId.value
                if (id != 0L && chats.modelKey(id) == null) _chatId.compareAndSet(id, 0L)
                val found = initialModelKey()
                choice.update { it.lookedUp(found) }
                // the library may have come first, and its pump found no model to answer with
                pump()
            }

        init {
            // a model that arrives (a download finishes) answers what was held
            hs.launch {
                library.filterNotNull().collect { models ->
                    // what waited for the embedder can go on: a held message by itself, a draft by its Send
                    if (models.any { it.key == Catalog.embedder.key }) {
                        _limit.update { it?.takeUnless { now -> now.action == LimitAction.GetEmbedder } }
                    }
                    pump()
                }
            }
            // the hub's values for a model the catalog lacks are looked up once the chat's model is on the phone, so
            // its first reply has them as the later ones do; never before, since the lookup would then read the file's
            // header over the network (D64); it runs in the background and never holds a turn
            hs.launch { chosen.onPhone.collect { card(it) } }
            // the header's word on what a model can do, once it is on the phone: the chip, photos and the mic show
            // before the first load (D155); read once, on the phone, never over the network. The latest model's read
            // starts at once: a slow one for the model left behind is cancelled, and read again when it is chosen
            hs.launch { chosen.onPhone.collectLatest { sensesReader.ensure(it) } }
        }
    }

    /**
     * What a chat's conversation was made for: the model's [key]; its [loaded] model (a conversation lives inside one
     * load: after a release the same key loads a new model and the old conversation is closed with the old one, so it
     * is rebuilt from the stored rows); the [system] prompt (Settings › Instructions opens over the chat, which stays
     * open, so a changed setting applies at the next turn); and whether it has the library's search [tools].
     */
    private data class MadeFor(val key: HfModel, val loaded: Model, val system: String?, val tools: Boolean)

    /** A held message, with the chat and the model that answers it. */
    private class Held(val chatId: Long, val key: HfModel, val message: StoredMessage)

    companion object {
        /** Builder's call, settled here: at most four images per message. */
        const val MAX_IMAGES = 4
    }
}
