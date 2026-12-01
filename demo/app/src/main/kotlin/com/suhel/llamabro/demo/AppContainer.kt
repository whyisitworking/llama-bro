package com.suhel.llamabro.demo

import android.annotation.SuppressLint
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.PowerManager
import android.os.StatFs
import android.util.Log
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.preferencesDataStoreFile
import androidx.lifecycle.SavedStateHandle
import androidx.room.Room
import androidx.room.withTransaction
import androidx.work.WorkManager
import androidx.work.WorkerFactory
import com.suhel.llamabro.LlamaBro
import com.suhel.llamabro.Model
import com.suhel.llamabro.ModelTask
import com.suhel.llamabro.demo.audio.MediaVoicePlayer
import com.suhel.llamabro.demo.audio.Microphone
import com.suhel.llamabro.demo.audio.SampleSource
import com.suhel.llamabro.demo.audio.SessionFocus
import com.suhel.llamabro.demo.audio.SpeechOutput
import com.suhel.llamabro.demo.audio.TrackSpeech
import com.suhel.llamabro.demo.audio.VoiceFocus
import com.suhel.llamabro.demo.audio.VoiceRecorder
import com.suhel.llamabro.demo.chat.ChatDocuments
import com.suhel.llamabro.demo.chat.ChatEngine
import com.suhel.llamabro.demo.chat.ChatLibrary
import com.suhel.llamabro.demo.chat.ChatServing
import com.suhel.llamabro.demo.chat.DocumentIndexes
import com.suhel.llamabro.demo.chat.HostState
import com.suhel.llamabro.demo.chat.ModelHost
import com.suhel.llamabro.demo.chat.ModelMemory
import com.suhel.llamabro.demo.chat.SamplingStore
import com.suhel.llamabro.demo.chat.Streamer
import com.suhel.llamabro.demo.chat.TitleAsker
import com.suhel.llamabro.demo.chat.VoiceChat
import com.suhel.llamabro.demo.chat.fitKey
import com.suhel.llamabro.demo.chat.loaded
import com.suhel.llamabro.demo.chat.recommendedCard
import com.suhel.llamabro.demo.chat.sdkStream
import com.suhel.llamabro.demo.chat.sdkTitle
import com.suhel.llamabro.demo.chat.senses
import com.suhel.llamabro.demo.data.AudioStore
import com.suhel.llamabro.demo.data.ChatRepository
import com.suhel.llamabro.demo.data.DocumentStore
import com.suhel.llamabro.demo.data.ImageStore
import com.suhel.llamabro.demo.data.SettingsRepository
import com.suhel.llamabro.demo.data.TokenStore
import com.suhel.llamabro.demo.data.db.ChatDatabase
import com.suhel.llamabro.demo.data.db.MessageDocument
import com.suhel.llamabro.demo.library.ChatBeside
import com.suhel.llamabro.demo.library.EmbedderEstimate
import com.suhel.llamabro.demo.library.EmbedderFit
import com.suhel.llamabro.demo.library.EmbedderHost
import com.suhel.llamabro.demo.library.LibraryRepository
import com.suhel.llamabro.demo.library.LongDocuments
import com.suhel.llamabro.demo.library.PagesRead
import com.suhel.llamabro.demo.library.TextImport
import com.suhel.llamabro.demo.models.Catalog
import com.suhel.llamabro.demo.models.DeviceFacts
import com.suhel.llamabro.demo.models.DownloadScheduler
import com.suhel.llamabro.demo.models.DownloadStatus
import com.suhel.llamabro.demo.models.FitView
import com.suhel.llamabro.demo.models.HubRepository
import com.suhel.llamabro.demo.models.ModelDiscovery
import com.suhel.llamabro.demo.models.ModelNotifications
import com.suhel.llamabro.demo.models.ModelRemover
import com.suhel.llamabro.demo.models.ModelRepository
import com.suhel.llamabro.demo.models.Names
import com.suhel.llamabro.demo.models.SizeTier
import com.suhel.llamabro.demo.models.WorkDownloadScheduler
import com.suhel.llamabro.demo.models.connection
import com.suhel.llamabro.demo.models.installedModel
import com.suhel.llamabro.demo.server.NetworkState
import com.suhel.llamabro.demo.server.ServerKey
import com.suhel.llamabro.demo.server.ServerMode
import com.suhel.llamabro.demo.server.ServerSettings
import com.suhel.llamabro.demo.server.thermalReadings
import com.suhel.llamabro.demo.ui.Screens
import com.suhel.llamabro.demo.ui.chat.ChatAudio
import com.suhel.llamabro.demo.ui.chat.ChatSamplingViewModel
import com.suhel.llamabro.demo.ui.chat.ChatViewModel
import com.suhel.llamabro.demo.ui.chat.DraftFiles
import com.suhel.llamabro.demo.ui.chat.MessageStyle
import com.suhel.llamabro.demo.ui.chat.SwitcherViewModel
import com.suhel.llamabro.demo.ui.chat.messageStyle
import com.suhel.llamabro.demo.ui.library.EmbedderControl
import com.suhel.llamabro.demo.ui.library.EmbedderDownload
import com.suhel.llamabro.demo.ui.library.LibraryControl
import com.suhel.llamabro.demo.ui.library.LibraryViewModel
import com.suhel.llamabro.demo.ui.models.DownloadViews
import com.suhel.llamabro.demo.ui.models.DownloadsViewModel
import com.suhel.llamabro.demo.ui.models.ModelEntry
import com.suhel.llamabro.demo.ui.models.ModelSheetViewModel
import com.suhel.llamabro.demo.ui.models.ModelsViewModel
import com.suhel.llamabro.demo.ui.models.shown
import com.suhel.llamabro.demo.ui.server.PhoneFacts
import com.suhel.llamabro.demo.ui.server.ServerControl
import com.suhel.llamabro.demo.ui.server.ServerViewModel
import com.suhel.llamabro.demo.ui.settings.SettingsViewModel
import com.suhel.llamabro.demo.ui.shell.ShellViewModel
import com.suhel.llamabro.demo.voice.Dictation
import com.suhel.llamabro.demo.voice.VoiceConversation
import com.suhel.llamabro.hub.HfModel
import com.suhel.llamabro.hub.LlamaBroHub
import com.suhel.llamabro.hub.work.LlamaBroWorkerFactory
import com.suhel.llamabro.rag.Library
import com.suhel.llamabro.server.Advertise
import com.suhel.llamabro.server.PairingRequest
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import okio.FileSystem
import okio.Path.Companion.toOkioPath
import java.io.File
import java.time.ZoneId

/**
 * Manual wiring (no DI framework). Collaborators arrive as constructor parameters with production defaults, so tests
 * inject fakes or fresh files; the repositories, the host and the chat engine are built here, once.
 */
class AppContainer(
    val app: DemoApp,
    val llamaBro: LlamaBro = LlamaBro.create(app, app.llamaBroConfig),
    /** The SDK's hub; tests pass `FakeLlamaBroHub`'s (D70, D75). */
    val hub: LlamaBroHub = LlamaBroHub.create(app, app.hubConfig),
    val scheduler: DownloadScheduler = WorkDownloadScheduler(lazy { WorkManager.getInstance(app) }),
    databaseName: String = "chats.db",
    settingsName: String = "settings",
    val clock: () -> Long = System::currentTimeMillis,
    val database: ChatDatabase = Room.databaseBuilder(app, ChatDatabase::class.java, databaseName).build(),
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO + logFailures),
    settingsStore: DataStore<Preferences> =
        PreferenceDataStoreFactory.create(scope = scope) { app.preferencesDataStoreFile(settingsName) },
    val tokenStore: TokenStore = TokenStore(app),
    discoveryOverride: ModelDiscovery? = null,
    /**
     * Whether Get asks for the notification permission first; the phone tests turn it off, since a test can't answer
     * the system's dialog.
     */
    val asksForNotifications: Boolean = true,
    val images: ImageStore = ImageStore(File(app.filesDir, "images")),
    /** How a turn reaches the model; the phone tests script timing here, the app leaves it. */
    streamer: Streamer? = null,
    /** Voice messages' recordings (D76). */
    val audio: AudioStore = AudioStore(File(app.filesDir, "audio")),
    /** Attached documents' texts and indexes, out of backups as the library is. */
    val documents: DocumentStore = DocumentStore(File(app.noBackupFilesDir, "documents")),
    /**
     * Where a voice message's samples come from: the microphone, opened only after the chat screen has the permission
     * (D76); the phone tests give scripted samples.
     */
    @SuppressLint("MissingPermission") val microphone: () -> SampleSource = { Microphone(app) },
    /**
     * Voice mode's microphone (D100): the voice call's source, whose echo cancellation keeps the reply out of it, under
     * the session's focus (D147); opened only after the chat screen has the permission. The phone tests give scripted
     * samples.
     */
    @SuppressLint("MissingPermission")
    val voiceMicrophone: (SessionFocus) -> SampleSource = {
        Microphone(app, android.media.MediaRecorder.AudioSource.VOICE_COMMUNICATION, it)
    },
    /** Where read-aloud speaks, at its sample rate (D141); the phone tests play nothing. */
    val speech: (rate: Int) -> SpeechOutput = { TrackSpeech(app, it) },
    /** Where voice mode speaks a reply, at its sample rate, under the session's focus (D100, D147). */
    val voiceSpeech: (
        rate: Int,
        focus: SessionFocus,
    ) -> SpeechOutput = { rate, focus -> TrackSpeech(app, rate, focus) },
    /** Voice mode's one claim on the phone's audio for a session (D147); the phone tests take none. */
    val voiceFocus: () -> SessionFocus = { VoiceFocus(app) },
    /** The library as a chat uses it (docs/design/rag.md); the phone tests pass one over passages they choose. */
    chatLibraryOverride: ChatLibrary? = null,
    /** Writes chats' titles with the model (D220); the phone tests leave it out, or script it. */
    askTitle: TitleAsker? = ::sdkTitle,
) : Screens {
    /** The app's own scope: work that outlives a screen or a view model runs here, never in an ad-hoc scope. */
    val appScope: CoroutineScope get() = scope

    val chats: ChatRepository = ChatRepository(database.chatDao(), images, clock, audio, documents)
    val settings: SettingsRepository = SettingsRepository(settingsStore)
    val host: ModelHost = ModelHost(llamaBro, { hub.installedModel(it) }, scope)
    val models: ModelRepository =
        ModelRepository(hub, settings, scheduler, scope, host, chats.lastUsed(), recordsDao = database.hubCacheDao())

    /**
     * A reply left `Streaming` by a dead process becomes `Stopped` (Review focus 2). Once per process, before the
     * engine's first turn: run any later and it would mark a reply this process has just started as stopped.
     */
    private val recovery =
        scope.async(start = CoroutineStart.LAZY) {
            step("recover interrupted replies") { chats.recoverInterrupted() }
            step("sweep orphan files") { chats.sweepOrphans() }
        }

    private suspend fun step(what: String, block: suspend () -> Unit) {
        try {
            block()
        } catch (e: CancellationException) {
            throw e
        } catch (
            @Suppress("TooGenericExceptionCaught") e: Exception,
        ) {
            Log.w("AppContainer", "could not $what: ${e.javaClass.simpleName}")
        }
    }

    /** Starts the recovery of interrupted replies at launch; the first turn waits for it either way. */
    fun recoverInterrupted() {
        recovery.start()
    }

    /**
     * Server mode (docs/design/server.md §3): the held model served to the Wi-Fi behind a key kept with the settings,
     * announced as "Llama Bro".
     */
    private val serverKey = ServerKey(ServerSettings(settingsStore))

    val server: ServerMode =
        ServerMode(
            host,
            settings,
            serverKey,
            scope,
            advertise = Advertise("Llama Bro", app),
            clock = clock,
            // engine is built below; the hook runs only after a stop, long after construction
            onStopped = { engine.releaseModelIfIdle() },
        )

    /** What the Models page's swipe and a model's card remove with. */
    private val modelRemover = ModelRemover(models, scope, { server.served.value }, server::stop)

    /** The phone's Wi-Fi addresses and charger, for the Server page and the serving notification. */
    val network: NetworkState by lazy { NetworkState().also { it.watch(app) } }

    /** Server mode as the Server page drives it. */
    private val serverControl =
        object : ServerControl {
            override val state = server.state
            override val served = server.served
            override val log = server.log
            override val key = serverKey.value
            override val busy = server.busy

            override suspend fun start(model: HfModel, slots: Int) = server.start(model, slots)

            override suspend fun stop() = server.stop()

            override suspend fun renewKey() {
                server.renewKey()
            }

            override val pairing = server.pairing

            override fun answerPairing(request: PairingRequest, approved: Boolean) =
                server.answerPairing(request, approved)
        }

    /**
     * The Library's embedder (docs/design/rag.md), in its own host beside the chat model's: under the chip chosen in
     * Settings › Processor (D72), after a fit estimate that keeps room for the chat model.
     */
    val embedders: EmbedderHost =
        EmbedderHost(
            llamaBro,
            source = { hub.installedModel(it) },
            policy = {
                settings.settings
                    .first()
                    .chip.policy
            },
            estimate = { key, policy, reserveBytes ->
                val fit =
                    llamaBro.estimateFit(hub.installedModel(key)) {
                        task = ModelTask.Embedding()
                        devicePolicy = policy
                        memoryReserveMib += (reserveBytes / BYTES_PER_MIB).toInt()
                    }
                EmbedderEstimate(fit.fits, fit.bytesAtMinimum, fit.budgetBytes)
            },
            beside = ::chatBeside,
            scope = scope,
        )

    /**
     * The chat model the embedder loads beside: the one in memory, which the free memory already leaves out, or else
     * the default model, whose files' size is kept free for the next chat.
     */
    private suspend fun chatBeside(): ChatBeside? =
        when (val state = host.state.value) {
            is HostState.Ready -> {
                ChatBeside(Names.of(state.key), reserveBytes = 0, loaded = true)
            }

            else -> {
                models.library
                    .first()
                    .firstOrNull { it.isDefault }
                    ?.let { ChatBeside(it.name, it.totalBytes, loaded = false) }
            }
        }

    private val importer = TextImport(app.contentResolver)

    /** The person's documents, under `noBackupFilesDir`: the vectors can be rebuilt, so backups don't carry them. */
    val library: LibraryRepository =
        LibraryRepository(
            FileSystem.SYSTEM,
            File(app.noBackupFilesDir, "library").toOkioPath(),
            embedders,
            Catalog.embedder.key,
            scope,
            read = importer::document,
            texts = File(app.noBackupFilesDir, "library-texts").toOkioPath(),
        )

    /** The library as a chat answers from it: "Use my library", its search, and a source's document. */
    private val chatLibrary: ChatLibrary =
        chatLibraryOverride ?: object : ChatLibrary {
            override val hasDocuments = library.documents.map { it.isNotEmpty() }.distinctUntilChanged()

            override suspend fun <T> use(block: suspend (Library) -> T): T = library.leased(block)

            override suspend fun documentText(documentId: String) = library.documentText(documentId)
        }

    /** The Library's embedder as the page drives it, with its download from the models' library. */
    private val embedderControl =
        object : EmbedderControl {
            private val key = Catalog.embedder.key
            private val onPhone = models.library.map { all -> all.any { it.key == key } }.distinctUntilChanged()

            // the Models panel's own words for every stage, so a paused or stopped download is never "Get"
            override val download =
                combine(onPhone, models.shown(key), models.downloading.map { key in it }) { onPhone, status, queued ->
                    when {
                        onPhone || status is DownloadStatus.Complete -> {
                            EmbedderDownload.OnPhone
                        }

                        status == DownloadStatus.Absent && !queued -> {
                            EmbedderDownload.Absent
                        }

                        else -> {
                            // a queued download that hasn't started is Absent with a place in the queue: Waiting
                            val view = checkNotNull(DownloadViews.of(key, status, recordBytes = null)) { "no view" }
                            EmbedderDownload.Arriving(view)
                        }
                    }
                }.distinctUntilChanged()

            // what decides the fit: the chat model in memory, the default model whose room is kept, whether the
            // embedder is in memory, and the chip it loads under. It is also asked again when a load is refused for
            // room, and when a chat model's close has returned, as its memory comes back (the estimate waits for it)
            private val changes =
                combine(
                    host.state.map { it.fitKey() }.distinctUntilChanged(),
                    models.library.map { all -> all.firstOrNull { it.isDefault }?.let { it.key to it.totalBytes } },
                    embedders.loaded,
                    settings.settings.map { it.chip }.distinctUntilChanged(),
                ) { _, _, _, _ -> }

            // the newest ask reads the memory as it is now, so its answer stands and an older ask is dropped
            @OptIn(ExperimentalCoroutinesApi::class)
            override val fit: Flow<EmbedderFit?> =
                combine(onPhone, changes, host.closes, embedders.refusals) { onPhone, _, _, _ -> onPhone }
                    .mapLatest { onPhone -> if (onPhone) embedders.fit(key) else null }

            override val chatModel =
                host.state
                    .map { state ->
                        state.loaded()?.key?.let(Names::of)
                    }.distinctUntilChanged()

            override val replying get() = memory.replying

            override val inUse = embedders.inUse

            override fun get() = models.get(key)

            override fun pause() = models.pause(key)

            override suspend fun stop() = models.cancel(key).await()

            // refused while a use holds the embedder; otherwise it is let go and no use can hold it until the file is
            // gone, which is one operation of the host's (a lease taken between the two would map the deleted file)
            override suspend fun remove(): Boolean = embedders.removing { models.remove(key) } ?: false

            override suspend fun unloadChatModel() {
                memory.unload()
            }
        }

    /** The library as the Library page drives it. */
    private val libraryControl =
        object : LibraryControl {
            override val pages = library.pages
            override val documents = library.documents
            override val mismatch = library.mismatch
            override val activity = library.activity

            override suspend fun nameOf(uri: Uri) = importer.nameOf(uri)

            override fun import(uri: Uri, name: String) = library.import(uri, name)

            override fun cancelImport(id: String) = library.cancelImport(id)

            override fun dismissFailure(id: String) = library.dismissFailure(id)

            override suspend fun remove(id: String) = library.remove(id)

            override suspend fun rebuild() = library.rebuild()

            override suspend fun search(query: String) = library.search(query)

            override suspend fun documentText(id: String, limit: Int?) = library.documentText(id, limit)
        }

    private val longDocuments =
        LongDocuments(FileSystem.SYSTEM, documents, embedders, Catalog.embedder.key, onPhone = {
            models.library.first().any { it.key == Catalog.embedder.key }
        })

    /** A chat's attached documents, and the indexes of its long ones. */
    private val chatDocuments =
        ChatDocuments(
            documents,
            object : DocumentIndexes {
                override suspend fun hasEmbedder() = longDocuments.hasEmbedder()

                override suspend fun fits() = longDocuments.fits()

                override suspend fun <T> use(
                    document: MessageDocument,
                    text: suspend () -> String,
                    block: suspend (Library) -> T,
                ): T = longDocuments.use(document, text, block)
            },
        )

    /** Runs every chat (one handle per open chat); the chat screens read it. */
    val engine: ChatEngine =
        ChatEngine(
            chats,
            host,
            models,
            settings,
            clock,
            scope,
            streamer = streamer ?: ::sdkStream,
            beforeTurn = recovery::await,
            card = { sampling.card(it) },
            readSenses = { key -> hub.capabilities(key)?.senses(Catalog.byRepo(key.repo)) },
            served = server.served,
            chatLibrary = chatLibrary,
            documents = chatDocuments,
            askTitle = askTitle,
        )

    /** The loaded model as Settings › Memory and the model sheet show it, with Unload (D59). */
    val memory: ModelMemory by lazy { ModelMemory(host, engine, models.library) }

    /**
     * Each model's and each chat's sampling values (D60), with the hub's for models the catalog lacks (D79), looked up
     * in the background on the app's scope.
     */
    val sampling: SamplingStore by lazy { SamplingStore(settings, chats, { hub.recommendedCard(it) }, scope) }

    /** The SDK's search, a repo's files and a model's fit; the phone tests pass a fake in [discoveryOverride]. */
    val discovery: ModelDiscovery =
        discoveryOverride ?: ModelDiscovery(hub)

    /** The Hub's facts kept in Room (docs/design/models-page.md §1): screens read it and refresh on open. */
    val hubCache: HubRepository =
        HubRepository(
            discovery,
            database.hubCacheDao(),
            scope,
            { writes -> database.withTransaction { writes() } },
            clock,
        )

    /**
     * Creates the SDK's download worker on this container's hub (D75), so a download runs with the app's token and
     * its progress is the hub's [ModelRepository] reads; the notifications speak in the app's words.
     */
    val workers: WorkerFactory by lazy { LlamaBroWorkerFactory(hub, ModelNotifications(MainActivity::downloads)) }

    @Volatile private var facts: DeviceFacts? = null

    /**
     * The memory budget (half the phone's RAM, D101) and chips, read from the SDK the first time a screen asks; the
     * chip fits use is the one chosen in Settings › Processor when this phone has it (D72).
     */
    suspend fun deviceFacts(): DeviceFacts =
        (facts ?: DeviceFacts.read(llamaBro).also { facts = it }).preferring(
            settings.settings
                .first()
                .chip.kind,
        )

    /**
     * Reads the phone's facts once, in the background, as the app starts: they are local, but the first read asks
     * the SDK for its devices (~800 ms on the phone), and the Models page and a model's card wait for them to draw
     * their fit.
     */
    fun readDeviceFacts() {
        scope.launch(Dispatchers.Default) { deviceFacts() }
    }

    // ---- the screens' view models (see [Screens]) -----------------------------------------------------------------

    override fun shellViewModel(saved: SavedStateHandle) =
        ShellViewModel(
            chats,
            settings,
            models,
            savedState = saved,
            deleteChat = { engine.delete(it) },
            serving = server.served.map { it != null },
        )

    override fun settingsViewModel() = SettingsViewModel(settings, tokenStore, models, memory, sampling, ::deviceFacts)

    override fun downloadsViewModel() =
        DownloadsViewModel(models, settings.arrivedDownloads, settings::seeArrived, connection(app), Dispatchers.IO) {
            StatFs(app.filesDir.path).availableBytes
        }

    override fun modelsViewModel(initialQuery: String, initialIntro: Boolean?, saved: SavedStateHandle) =
        ModelsViewModel(
            hub = hubCache,
            models = models,
            facts = ::deviceFacts,
            freeBytes = { StatFs(app.filesDir.path).availableBytes },
            firstRunSeen = settings.settings.map { it.seenFirstRun },
            markFirstRunSeen = settings::markFirstRunSeen,
            useForNewChats = { key ->
                // as first run's Get did: new chats use the model, and one opens on it
                settings.setLastModel(key.toString())
            },
            initialQuery = initialQuery,
            initialIntro = initialIntro,
            clock = clock,
            zone = ZoneId.systemDefault(),
            io = Dispatchers.IO,
            asksForNotifications = asksForNotifications,
            savedState = saved,
            searchFilters = settings.settings.map { it.searchFilters }.distinctUntilChanged(),
            saveSearchFilters = settings::updateSearchFilters,
            remover = modelRemover,
        )

    override fun modelSheetViewModel(row: ModelEntry, onExactFit: (FitView) -> Unit, startTier: SizeTier?) =
        ModelSheetViewModel(
            row,
            hubCache,
            models,
            ::deviceFacts,
            onExactFit = onExactFit,
            startTier = startTier,
            asksForNotifications = asksForNotifications,
            related = discovery::related,
            remover = modelRemover,
            pinDefault = settings::pinDefault,
            background = scope,
        )

    override fun serverViewModel() =
        ServerViewModel(
            serverControl,
            models.library,
            PhoneFacts(
                network.addresses,
                network.charging,
                // read while the page shows, off the main thread: each read is a call into the system
                thermalReadings(app.getSystemService(PowerManager::class.java)).flowOn(Dispatchers.Default),
            ),
            scope,
        )

    override fun libraryViewModel() =
        LibraryViewModel(
            libraryControl,
            embedderControl,
            Catalog.embedder.realName,
            Catalog.embedder.modelBytes,
            scope,
        )

    override fun switcherViewModel(handle: ChatEngine.ChatHandle) =
        SwitcherViewModel(
            library = models.library,
            // the estimates follow the chip chosen in Settings › Processor (D72), which the other pane can change
            // meanwhile
            facts =
                settings.settings
                    .map { it.chip }
                    .distinctUntilChanged()
                    .map { deviceFacts() },
            inMemory = memory.inMemory,
            replying = memory.replying,
            chatId = handle.chatId,
            chatSampling = chats::sampling,
            pinDefault = settings::pinDefault,
            unloadModel = { memory.unload() },
            background = scope,
        )

    override fun chatSamplingViewModel(chatId: Long, key: HfModel) =
        ChatSamplingViewModel(
            layers = sampling.chat(key, chatId),
            setKnob = { knob, value -> sampling.setChat(chatId, knob, value) },
            resetAll = { sampling.resetChat(chatId) },
            background = scope,
        )

    override fun chatViewModel(
        chatId: Long,
        startModel: HfModel?,
        styles: Flow<MessageStyle>?,
        saved: SavedStateHandle,
    ) = ChatViewModel(
        engine.open(chatId, ChatViewModel.newChatChoices(saved, startModel)),
        styles ?: settings.settings.map { it.layout.messageStyle() },
        saveImage = { images.save(it, app.contentResolver) },
        draftThumbnail = { draftThumbnail(images.draftFile(it)) },
        discardImages = { images.deleteDrafts(it) },
        draftPictureExists = { images.draftFile(it).exists() },
        clock = clock,
        titles = { id ->
            if (id == 0L) emptyFlow() else chats.chats().map { all -> all.firstOrNull { it.id == id }?.title }
        },
        savedState = saved,
        background = scope,
        audio = chatAudio(),
        servingMode = ChatServing({ server.served.value }, server::blocksSwitch, server::stop),
        // a chat's own document is named by its file, a library's by its id
        documentText = { id -> chatDocumentText(id) ?: chatLibrary.documentText(id) },
        draftFiles = draftFiles,
    )

    private suspend fun chatDocumentText(id: String): String? =
        withContext(Dispatchers.IO) {
            documents.file(id).takeIf { '/' !in id && it.isFile }?.let { runCatching { it.readText() }.getOrNull() }
        }

    private val draftFiles =
        object : DraftFiles {
            override suspend fun nameOf(uri: Uri) = importer.nameOf(uri)

            override suspend fun read(uri: Uri, onPage: suspend (PagesRead) -> Unit) = importer.read(uri, onPage)

            override suspend fun save(text: String) = documents.save(text)

            override suspend fun discard(file: String) = documents.deleteDraft(file)

            override fun exists(file: String) = documents.draftFile(file).exists()
        }

    /**
     * The chat's audio features: the recorder, the player, voice mode, dictation and read-aloud (D76, D100, D140,
     * D141).
     */
    private fun chatAudio() =
        ChatAudio(
            recorder = VoiceRecorder(audio, microphone, scope),
            player = MediaVoicePlayer(scope),
            voiceModeStart = ::voiceConversation,
            dictationStart = ::dictation,
            dictationLanguage = {
                settings.settings
                    .first()
                    .voice.dictationLanguage
            },
            micHint = settings.settings.map { !it.voice.seenMicHint },
            onMicHintSeen = { settings.voice.setSeenMicHint() },
            speech = speech,
            chosenVoice = {
                settings.settings
                    .first()
                    .voice.name
            },
        )

    private fun voiceConversation(chat: VoiceChat): VoiceConversation {
        val focus = voiceFocus()
        return VoiceConversation(
            chat.append,
            chat.key,
            chat.name,
            { slots, limit -> engine.holdModel(chat.key, chat.name, slots, limit) },
            settings,
            chats,
            audio,
            { voiceMicrophone(focus) },
            { voiceSpeech(it, focus) },
            scope,
            Dispatchers.Main.immediate,
            clock = clock,
            focus = focus,
        )
    }

    /** A dictation over [model] (D140): the microphone into a new recording in app storage, in [language]. */
    private fun dictation(model: Model, language: String?) =
        Dictation(model, microphone, audio.file(audio.newName()), scope, language)

    /** For tests that build a container per test: stops DataStore's scope and closes the database. */
    fun close() {
        scope.cancel()
        // a write already under way (a stopped reply is saved even when cancelled) must finish before the database
        // closes. The join also ends the model's leases, so closing it doesn't wait for a reply: a chat turn's and a
        // reading aloud's in their `finally`, voice mode's in its session's `finally` or, when no step is left to end
        // the session, in its keeper (F195). Dictation's hold goes when its view model is cleared, not with the scope.
        runBlocking { scope.coroutineContext[Job]?.join() }
        // the server's lease too, or the release below would wait for it
        runBlocking { server.stop() }
        runBlocking { host.release() }
        runBlocking { embedders.release() }
        database.close()
    }
}

/**
 * The app scope's last resort: background work that fails with nothing to catch it (a full disk, a database error) is
 * logged and ends only itself. Unhandled, it would reach the thread's handler and close the app.
 */
private const val BYTES_PER_MIB = 1024L * 1024

private val logFailures =
    CoroutineExceptionHandler { _, e -> Log.e("AppContainer", "background work failed", e) }

/** A draft picture, downscaled once more for its 64 dp preview (the saved one is at most 1024 px). */
private fun draftThumbnail(file: File): ImageBitmap? {
    val options = BitmapFactory.Options().apply { inSampleSize = 2 } // half of 1024 px is sharp for 64 dp
    return BitmapFactory.decodeFile(file.path, options)?.asImageBitmap()
}
