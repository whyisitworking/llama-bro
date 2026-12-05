package com.suhel.llamabro.demo.chat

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
import com.suhel.llamabro.demo.runtime.DocumentLimits
import com.suhel.llamabro.demo.runtime.HostState
import com.suhel.llamabro.demo.runtime.Limit
import com.suhel.llamabro.demo.runtime.LimitAction
import com.suhel.llamabro.demo.runtime.Limits
import com.suhel.llamabro.demo.runtime.ModelHold
import com.suhel.llamabro.demo.runtime.ModelHost
import com.suhel.llamabro.demo.runtime.ModelLeases
import com.suhel.llamabro.demo.runtime.holdUncancelled
import com.suhel.llamabro.demo.runtime.label
import com.suhel.llamabro.hub.HfModel
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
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
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.util.concurrent.ConcurrentHashMap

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
    val configure = options.configure()
    return if (options.continues) convo.resume(configure) else convo.send(text, *media, options = configure)
}

/** These options in a request, streamed or counted. */
internal fun TurnOptions.configure(): RequestOptions.Builder.() -> Unit {
    val options = this
    return {
        options.level?.let { level -> reasoning { Thinking.configure(level, this) } }
        sampling = options.sampling
    }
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
private fun ChatRepository.draftMessage(
    text: String,
    images: List<String>,
    voice: NewVoice?,
    document: MessageDocument?,
) = StoredMessage(
    id = 0,
    chatId = 0,
    position = Int.MAX_VALUE,
    kind = MessageKind.User,
    text = text,
    reasoning = null,
    reasoningMillis = null,
    // the count opens them
    images = images.map(::draftImage),
    modelKey = null,
    sentAt = 0,
    wordsPerSecond = null,
    state = MessageState.Held,
    failure = null,
    voice = voice?.let { StoredVoice(recording(it.name), it.millis, it.levels) },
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
    /** What a line calls a model whose name isn't known, in the phone's language ("This model"). */
    private val unnamedModel: () -> String = { "" },
) {
    private val leases =
        ModelLeases(host, settings, served = { served.value }) { key, info -> rememberSenses(settings, key, info) }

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

    /**
     * The owner of each chat's turns, by id; a new chat's is here once the chat is created. Kept once its screens are
     * left, so that a message still being sent and what a new screen asks go through the same one.
     */
    private val turns = ConcurrentHashMap<Long, ChatTurns>()

    private fun newTurns() = ChatTurns(scope) { block -> titles.holdBack { block() } }

    /**
     * [chatId] 0 is a new chat, and so is a [chatId] whose chat is gone (a restored screen can name one): it is created
     * with its first message, with what [choices] says (a model card's "Chat with", or what the screen saved). Until
     * then nothing is stored, so a new chat left without a message leaves none behind. A chat that exists ignores
     * [choices].
     */
    fun open(chatId: Long, choices: NewChatChoices = NewChatChoices()): ChatHandle = ChatHandle(chatId, choices)

    /** As above, for a new chat on [startModel]. */
    fun open(chatId: Long, startModel: HfModel): ChatHandle = open(chatId, NewChatChoices(startModel))

    /**
     * Stops every reply under way, keeping what arrived, as Stop would: the reply notification's Stop, and Android's
     * limit on how long a reply may run in the background (D59).
     */
    fun stopAllReplies() = turns.values.forEach { it.stop() }

    /**
     * Deletes [chatId] from outside its screen (the drawer), on the app's scope so leaving the screen doesn't stop it:
     * a reply streaming into it is stopped first, and no other held message of it is answered after, since a reply
     * reads the chat's pictures and recordings from their files until it ends (D87). Its title is stopped too.
     */
    fun delete(chatId: Long): Job =
        scope.launch {
            val ended = turns.computeIfAbsent(chatId) { newTurns() }
            ended.end()
            titles.forget(chatId)
            chats.delete(chatId)
            // a screen restored with its id is a new chat, which takes messages
            turns.remove(chatId, ended)
        }

    // the chat's facade, as Conversation is the SDK's: each public function is one thing the chat screen does
    @Suppress("TooManyFunctions")
    @OptIn(ExperimentalCoroutinesApi::class)
    inner class ChatHandle internal constructor(initialChatId: Long, choices: NewChatChoices) {
        private val turns =
            if (initialChatId == 0L) newTurns() else this@ChatEngine.turns.computeIfAbsent(initialChatId) { newTurns() }

        /**
         * One thread at a time for everything the chat's screens run, so a turn, a stop and an edit never see each
         * other half done.
         */
        private val confined = turns.dispatcher

        /**
         * What this screen observes, under the engine's scope: [close] ends it. What is asked of the chat isn't here
         * but in [turns], so it goes on when the screen is left.
         */
        private val hs = CoroutineScope(scope.coroutineContext + SupervisorJob(scope.coroutineContext[Job]) + confined)

        private val answerer =
            object : Answerer {
                override suspend fun next(skipped: Long?): Waiting? = nextHeld(skipped)
            }

        /** Ends this handle and the reply it streams, saved as stopped. Call it once, when its screen is gone. */
        fun close() {
            hs.cancel()
            turns.leave(answerer)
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

        val busy: StateFlow<Boolean> =
            turns.state.map { it.isBusy }.stateIn(hs, SharingStarted.Eagerly, turns.state.value.isBusy)

        // engine's own source: the turn's refusals and failures
        private val _limit = MutableStateFlow<Limit?>(null)
        val limit: StateFlow<Limit?> = _limit.asStateFlow()

        // the chat's, shared by its screens: written by the lookup, the first send and a switch
        private val choice = turns.model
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

        /**
         * The **+** offers a photo: the model sees, or nothing says yet whether it does (D246). Read from the header
         * before a load and corrected by it (D155), so it doesn't flicker while the model loads.
         */
        val offersPhotos: StateFlow<Boolean> =
            chosen.senses.map { !it.known || it.sees }.stateIn(hs, SharingStarted.Eagerly, true)

        /** The chat's use of the library: its "Use my library", and what a turn gets from it. */
        private val libraryUse = ChatLibraryUse(chats, chatLibrary, callsTools, choices.useLibrary)

        private val replies =
            ReplyStream(
                streamer,
                ReplyWriter(chats, _streaming, libraryUse.found, clock, frameMillis, writeMillis),
                CoroutineScope(scope.coroutineContext + confined),
            )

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

        private val prompts =
            ChatPrompts(::systemPrompt) { turnOptions(it.id, it.key, levelFor(it.key, it.model.info), false) }

        // ---- the user's actions -------------------------------------------------------------------------

        /**
         * Whether the message was taken: false while a reply is coming, for an empty message, when the chat has no
         * model at all, and for pictures or a [voice] message sent to a model that can't see or hear them (the limit
         * line says so). The caller keeps the draft when this is false.
         * A taken message is stored as held and answered as soon as its model is on the phone, which loads it. One with
         * a document is taken as any other, unless its model is loaded: then the document is decided first. One sent
         * while an edit, a regenerate or a switch is under way waits for it ([ChatTurns]), so an edit's cut never takes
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
            val draft = chats.draftMessage(text.trim(), names, voice, document)
            var sent = document
            var decidedFor: HfModel?
            do {
                turns.awaitChanges()
                if (empty || !canTake() || !hasModelFor(names.isNotEmpty(), voice != null)) return false
                decidedFor = choice.value.key
                // deciding takes time: a switch or a rewrite meanwhile has it decided again
                if (document != null) sent = decided(draft, decidedFor) ?: return false
            } while (turns.state.value.holdsSends || choice.value.key != decidedFor)
            if (!canTake()) return false
            _limit.value = DocumentLimits.searched().takeIf { sent?.whole == false }
            turns.unskip()
            store(text.trim(), names, voice, sent)
            return true
        }

        /**
         * The [draft]'s document with whether [key]'s model reads it whole; as it is unless that model is loaded, to be
         * decided before it is answered, so no draft waits in the bar for a load. Null when the draft can't be sent:
         * the limit line says why, and [failure] that it was the draft's.
         */
        private suspend fun decided(draft: StoredMessage, key: HfModel?): MessageDocument? {
            val document = checkNotNull(draft.document)
            if (key == null || !isLoaded(key) || models.library.first().none { it.key == key }) return document
            _limit.value = null
            // the turn after it says the load's notes
            val hold = holdUncancelled { leases.hold(key, Names.of(key), 1, _limit, notes = false) }
            val choice =
                try {
                    hold?.let { choiceForDraft(it.model, key, draft, document) }
                } finally {
                    hold?.release()
                }
            when (choice) {
                is DocumentChoice.Made -> return document.copy(whole = choice.whole)
                DocumentChoice.InTheTurn -> return document
                is DocumentChoice.Refused -> _limit.value = choice.limit
                null -> Unit // the load's line says why
            }
            failure.isAbout(RetryTarget.Draft)
            return null
        }

        private suspend fun choiceForDraft(
            model: Model,
            key: HfModel,
            draft: StoredMessage,
            document: MessageDocument,
        ): DocumentChoice {
            val documents = checkNotNull(documents) { "no documents here" }
            val id = _chatId.value
            val rows = rows()
            return documents.choiceForDraft(document, rows, model, libraryUse.givesPassages(id, model.info)) { text ->
                val whole = draft.copy(document = document.copy(whole = true), documentText = text)
                val read = documents.withTexts(rows)
                libraryUse.forTurn(id, model.info, draft.text, emptyList(), onFailure = {}) { library ->
                    prompts
                        .of(Asking(id, key, model), read, libraryUse.ask(whole, library), library)
                        .room(model, replyLimit(key, model))
                }
            }
        }

        private fun isLoaded(key: HfModel): Boolean = (host.state.value as? HostState.Ready)?.key == key

        /** The most tokens a reply may take. */
        private suspend fun replyLimit(key: HfModel, model: Model): Int {
            val level = levelFor(key, model.info)
            val length = settings.settings.first().replyLength
            return Thinking.replyTokens(level, length) ?: Thinking.replyTokens(level)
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
                turns.unskip()
                turns.wake()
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
            return choice.value.key ?: initialModelKey()?.also(turns::choose)
        }

        /**
         * A message can be taken now: no reply is coming, the chat isn't being deleted from the drawer (its rows would
         * point at a chat that is gone).
         */
        private fun canTake(): Boolean = turns.state.value.let { !it.isBusy && it != TurnState.Ended }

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
                turns.wake()
            }
        }

        /** Stops the turn, whether the model is still waking (the message stays held) or the reply is streaming. */
        fun stop() = turns.stop()

        /** Asks again from [position]; it happens also when the screen is left meanwhile. */
        fun regenerate(position: Int) {
            // with no user message before this reply there is nothing to ask again
            rewriteFrom(position) { rows ->
                rows.lastOrNull { it.isUserBefore(position) }?.let { Rewrite(askAgain = it.id) }
            }
        }

        /**
         * Replaces the message at [position] with [text] and asks it again. Whether it was taken, known once it is
         * stored: false for an empty text, a message that is gone or a chat being deleted. It is made also when the
         * screen is left meanwhile.
         */
        suspend fun edit(position: Int, text: String): Boolean {
            if (text.isBlank()) return false
            return rewriteFrom(position) { rows ->
                rows.firstOrNull { it.position == position }?.let { old ->
                    // its document's text is read again in full, and whether it goes whole stays as decided
                    Rewrite(heldMessage(text.trim(), old.images.map { it.name }, clock(), document = old.document))
                }
            }.await()
        }

        fun switchModel(key: HfModel) {
            turns.change {
                lookup.join()
                // an empty chat has no model to switch from: choosing one just sets it, with no divider, and a new one
                // is still not created (D220)
                val switching = isSwitch(rows())
                prompts.forget()
                _limit.value = null
                turns.choose(key)
                newChatModel.value = key
                val id = _chatId.value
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
         * creates it with the choice. Under [ChatTurns.rows], so a choice made while the chat is created isn't lost.
         */
        fun setUseLibrary(on: Boolean): Job =
            hs.launch {
                lookup.join()
                turns.rows.withLock { libraryUse.set(_chatId.value, on) }
            }

        // ---- the engine ----------------------------------------------------------------------------------

        /**
         * Cuts the chat from [position] and asks again (an edit, a regenerate): in one transaction, cuts, says
         * "Switched to" again where the cut removed it ([modelToRestate]) and does what [rewrite] makes of the rows
         * before the cut (null: nothing to rewrite).
         */
        private fun rewriteFrom(position: Int, rewrite: (List<StoredMessage>) -> Rewrite?): Deferred<Boolean> =
            turns.change {
                beforeTurn() // startup recovery changes rows and deletes files nothing names
                lookup.join()
                val id = _chatId.value
                val before = rows()
                val change = rewrite(before)
                if (change != null) {
                    _limit.value = null
                    val switched = modelToRestate(before, position, choice.value.key)
                    val notice = switched?.let { switchNotice(it, Names.of(it), clock()) }
                    // a title made from the rows about to go must not be written after they are gone
                    titles.forget(id)
                    chats.rewriteFrom(id, position, listOfNotNull(notice, change.message), change.askAgain)
                    prompts.forget()
                }
                change != null
            }

        /** The next message this screen can answer, as soon as its model is on the phone; see [Answerer]. */
        private suspend fun nextHeld(skipped: Long?): Waiting? {
            val id = _chatId.value.takeIf { it != 0L } ?: return null
            val key = choice.value.key?.takeIf { key -> library.value?.any { it.key == key } == true } ?: return null
            val rows = chats.messages(id).first()
            val next =
                rows.firstOrNull { it.kind == MessageKind.User && it.state == MessageState.Held && it.id != skipped }
                    ?: return null
            // before the chat's model loads: that takes far more memory than the search does
            if (documents?.interrupted(rows, next) == true) {
                _limit.value = DocumentLimits.notSearched()
                return null
            }
            return Waiting(next.id) { onReply -> answer(id, key, next, onReply) }
        }

        /**
         * Answers [user]; [onReply] runs once the reply row exists (the load worked and was not stopped). A document
         * not decided yet goes whole if its turn then leaves room for the reply, and is searched if it doesn't.
         */
        private suspend fun answer(id: Long, key: HfModel, user: StoredMessage, onReply: () -> Unit) =
            leasedTurn(key) { loaded ->
                rememberSenses(settings, key, loaded.info)
                val asking = Asking(id, key, loaded)
                val open = user.document?.takeIf { it.whole == null }
                if (documents == null || open == null) {
                    respond(asking, user, whole = null, onReply)
                } else {
                    when (documents.isShort(open, loaded)) {
                        true -> {
                            respond(asking, user, whole = true, onReply) ||
                                respond(asking, user, whole = false, onReply)
                        }

                        false -> {
                            respond(asking, user, whole = false, onReply)
                        }

                        null -> {
                            _limit.value = DocumentLimits.notSearched()
                        }
                    }
                }
            }

        /**
         * Answers [user] with its document as [whole] says (null: as it was decided), and stores that. False, with
         * nothing stored or asked, when it would go whole and leave no room for the reply. When something can't be
         * read or searched, the limit line says so and [user] stays held.
         */
        private suspend fun respond(
            asking: Asking,
            user: StoredMessage,
            whole: Boolean?,
            onReply: () -> Unit,
        ): Boolean {
            val attached = attached(user, whole) ?: return true
            val rows = attached.rows
            val stored = rows.first { it.id == user.id }
            val model = asking.model
            // the library: the search tool on a model that calls tools, else the passages in the turn
            val notSearched: (Exception) -> Unit = { _limit.value = Limits.libraryNotSearched() }
            return libraryUse.forTurn(asking.id, model.info, user.text, attached.hits, notSearched) { library ->
                val asked = libraryUse.ask(stored, library)
                val prompt = prompts.of(asking, rows, asked, library)
                if (whole == true) {
                    when (val room = prompt.room(model, replyLimit(asking.key, model))) {
                        Room.Enough -> {
                            chats.update(user.id, MessageChange(documentWhole = true))
                        }

                        Room.TooLittle -> {
                            return@forTurn false
                        }

                        is Room.Unknown -> {
                            _limit.value = room.limit
                            return@forTurn true
                        }
                    }
                }
                libraryUse.keep(stored, asked)
                prompts.keep(prompt)
                val replyId = chats.append(asking.id, replyStarted(asking.key, clock()))
                onReply()
                // a model that can't hear gets a note for each voice message, and the line says so (D76)
                if (!model.info.supportsAudio && rows.any { it.voice != null && it.position <= user.position }) {
                    _limit.value = Limits.cantHear(currentName())
                }
                val report = model.loadReport
                stream(prompt, replyId, user, ReplyDraft(clock, report.device.label, contextSize = report.contextSize))
                true
            }
        }

        /** What [user]'s turn reads ([ChatDocuments.attached]); null when a document refused it: the line says why. */
        private suspend fun attached(user: StoredMessage, whole: Boolean?): Attached.Ready? {
            val rows = chats.messages(user.chatId).first()
            val read =
                documents?.attached(rows, user, whole) { chats.update(user.id, MessageChange(documentWhole = false)) }
            when (read) {
                null -> return Attached.Ready(rows, emptyList())
                is Attached.Refused -> _limit.value = read.limit
                is Attached.Ready -> if (whole == false) _limit.value = DocumentLimits.searched()
            }
            return read as? Attached.Ready
        }

        /**
         * One turn's frame, for an answer and a continue: counted from before the load to its end, with
         * [block] run on the loaded model under a lease released when it ends; nothing runs when the load fails.
         */
        private suspend fun leasedTurn(key: HfModel, block: suspend (Model) -> Unit) =
            leases.counted {
                var lease: ModelHost.Lease? = null
                try {
                    beforeTurn()
                    val held = leases.load(key, Names.of(key), _limit) ?: return@counted
                    lease = held
                    block(held.model)
                } finally {
                    lease?.release()
                }
            }

        /**
         * Continues the cut reply at [position] (D60): the chat's last row, cut at its length limit, written by the
         * chat's model. The model reads the chat with that reply as its last message and goes on writing it, its
         * thinking or its answer; the new words join the same row, which may be cut again and continued again.
         */
        fun continueReply(position: Int) =
            turns.continueReply(answerer) {
                val id = _chatId.value
                val key = choice.value.key
                val rows = rows()
                val user = rows.lastOrNull { it.kind == MessageKind.User && it.position < position }
                val reply = rows.lastOrNull()?.takeIf { it.position == position && key != null && canContinue(it, key) }
                if (key == null || reply == null || user == null) {
                    null
                } else {
                    _limit.value = null
                    suspend { continueTurn(id, key, rows, reply, user) }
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
            prompts.forget()
            // the reply keeps the sources it has: a continue searches nothing
            libraryUse.found.clear()
            val options = turnOptions(id, key, levelFor(key, loaded.info), continues = true)
            val prompt = TurnPrompt(loaded.conversation(systemPrompt(), history), Message.User(emptyList()), options)
            chats.update(reply.id, MessageChange(state = MessageState.Streaming))
            val draft =
                ReplyDraft(
                    clock,
                    loaded.loadReport.device.label,
                    ReplyDraft.Continued(reply.text, reply.reasoning, reply.reasoningMillis),
                    loaded.loadReport.contextSize,
                )
            stream(prompt, reply.id, user, draft)
            prompts.forget()
        }

        private suspend fun stream(prompt: TurnPrompt, replyId: Long, user: StoredMessage, draft: ReplyDraft) {
            var whole = false
            try {
                when (val end = replies.run(prompt, replyId, user, draft, ::currentName)) {
                    ReplyEnd.Whole -> {
                        whole = true
                        // still this turn's model: a switch changes it only once the turn has ended
                        choice.value.key?.let { titles.want(user.chatId, it) }
                    }

                    is ReplyEnd.Failed -> {
                        _limit.value = end.limit
                    }
                }
            } finally {
                if (!whole) prompts.forget()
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
                        // the kept conversation doesn't have what was said: the next turn is made from the rows
                        withContext(confined + NonCancellable) { prompts.forget() }
                        if (row.kind == MessageKind.Assistant && row.state == MessageState.Done) {
                            titles.want(_chatId.value, key)
                        }
                    }
                }
            }

        /**
         * Stores [message] and returns its id, creating the chat with it when it is the first (D220): the one place a
         * chat is created. Not in the handle's scope, so voice mode can store the reply it stopped after [close]; and
         * one unit whatever happens to the caller, so a chat made is never made again. It fails on a chat being
         * deleted rather than write to one that is gone.
         */
        private suspend fun append(message: NewMessage): Long =
            withContext(confined + NonCancellable) {
                turns.rows.withLock {
                    check(turns.state.value != TurnState.Ended) { "the chat is being deleted" }
                    val id = _chatId.value
                    if (id != 0L) {
                        chats.append(id, message)
                    } else {
                        val key = checkNotNull(choice.value.key) { "a new chat has no model" }
                        val made = chats.createChat(key.toString(), message, libraryUse.pending.value)
                        this@ChatEngine.turns[made.chatId] = turns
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

        private fun currentName(): String = choice.value.key?.let(Names::of) ?: unnamedModel()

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
                turns.lookedUp(found)
                // the library may have come first, and found no model to answer with
                turns.wake()
            }

        init {
            turns.join(answerer)
            // a model that arrives (a download finishes) answers what was held
            hs.launch {
                library.filterNotNull().collect { models ->
                    // what waited for the embedder can go on: a held message by itself, a draft by its Send
                    if (models.any { it.key == Catalog.embedder.key }) {
                        _limit.update { it?.takeUnless { now -> now.action == LimitAction.GetEmbedder } }
                    }
                    turns.wake()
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

    companion object {
        /** At most four images per message. */
        const val MAX_IMAGES = 4
    }
}
