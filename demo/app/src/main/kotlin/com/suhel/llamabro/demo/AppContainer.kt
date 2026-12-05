package com.suhel.llamabro.demo

import android.annotation.SuppressLint
import android.util.Log
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.preferencesDataStoreFile
import androidx.room.Room
import androidx.room.withTransaction
import androidx.work.WorkManager
import androidx.work.WorkerFactory
import com.suhel.llamabro.LlamaBro
import com.suhel.llamabro.demo.audio.Microphone
import com.suhel.llamabro.demo.audio.SampleSource
import com.suhel.llamabro.demo.audio.SessionFocus
import com.suhel.llamabro.demo.audio.SpeechOutput
import com.suhel.llamabro.demo.audio.TrackSpeech
import com.suhel.llamabro.demo.audio.VoiceFocus
import com.suhel.llamabro.demo.chat.ChatDocuments
import com.suhel.llamabro.demo.chat.ChatEngine
import com.suhel.llamabro.demo.chat.ChatLibrary
import com.suhel.llamabro.demo.chat.ModelMemory
import com.suhel.llamabro.demo.chat.SamplingStore
import com.suhel.llamabro.demo.chat.Streamer
import com.suhel.llamabro.demo.chat.TitleAsker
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
import com.suhel.llamabro.demo.library.EmbedderHost
import com.suhel.llamabro.demo.library.LibraryRepository
import com.suhel.llamabro.demo.library.LongDocuments
import com.suhel.llamabro.demo.library.TextImport
import com.suhel.llamabro.demo.models.Catalog
import com.suhel.llamabro.demo.models.DeviceFacts
import com.suhel.llamabro.demo.models.DownloadScheduler
import com.suhel.llamabro.demo.models.HubRepository
import com.suhel.llamabro.demo.models.ModelDiscovery
import com.suhel.llamabro.demo.models.ModelNotifications
import com.suhel.llamabro.demo.models.ModelRemover
import com.suhel.llamabro.demo.models.ModelRepository
import com.suhel.llamabro.demo.models.WorkDownloadScheduler
import com.suhel.llamabro.demo.models.installedModel
import com.suhel.llamabro.demo.runtime.ModelHost
import com.suhel.llamabro.demo.server.NetworkState
import com.suhel.llamabro.demo.server.ServerKey
import com.suhel.llamabro.demo.server.ServerMode
import com.suhel.llamabro.demo.server.ServerSettings
import com.suhel.llamabro.demo.ui.Screens
import com.suhel.llamabro.hub.LlamaBroHub
import com.suhel.llamabro.hub.work.LlamaBroWorkerFactory
import com.suhel.llamabro.server.Advertise
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import okio.FileSystem
import okio.Path.Companion.toOkioPath
import java.io.File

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
) {
    /** The screens' view models, made from the parts below as each screen asks (D144). */
    val screens: Screens by lazy { AppScreens(this) }

    /** The app's own scope: work that outlives a screen or a view model runs here, never in an ad-hoc scope. */
    val appScope: CoroutineScope get() = scope

    val chats: ChatRepository = ChatRepository(database.chatDao(), images, clock, audio, documents)
    val settings: SettingsRepository = SettingsRepository(settingsStore)
    val host: ModelHost = ModelHost(llamaBro, { hub.installedModel(it) }, scope)
    val models: ModelRepository =
        ModelRepository(hub, settings, scheduler, scope, host, chats.lastUsed(), recordsDao = database.hubCacheDao())

    private val recovery = LaunchRecovery(chats, scope)

    /** Starts the recovery of interrupted replies at launch; the first turn waits for it either way. */
    fun recoverInterrupted() = recovery.start()

    /**
     * Server mode (docs/design/server.md §3): the held model served to the Wi-Fi behind a key kept with the settings,
     * announced as "Llama Bro".
     */
    internal val serverKey = ServerKey(ServerSettings(settingsStore))

    val server: ServerMode =
        ServerMode(
            host,
            settings,
            serverKey,
            scope,
            advertise = Advertise(app.getString(R.string.app_name), app),
            clock = clock,
            // engine is built below; the hook runs only after a stop, long after construction
            onStopped = { engine.releaseModelIfIdle() },
        )

    /** What the Models page's swipe and a model's card remove with. */
    internal val modelRemover = ModelRemover(models, scope, { server.served.value }, server::stop)

    /** The phone's Wi-Fi addresses and charger, for the Server page and the serving notification. */
    val network: NetworkState by lazy { NetworkState().also { it.watch(app) } }

    /**
     * The Library's embedder (docs/design/rag.md), in its own host beside the chat model's: under the chip chosen in
     * Settings › Processor (D72).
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
            scope = scope,
        )

    internal val importer = TextImport(app.contentResolver, app.getString(R.string.chat_unnamed_file))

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
    internal val chatLibrary: ChatLibrary = chatLibraryOverride ?: RepositoryChatLibrary(library)

    private val longDocuments =
        LongDocuments(FileSystem.SYSTEM, documents, embedders, Catalog.embedder.key, onPhone = {
            models.library.first().any { it.key == Catalog.embedder.key }
        })

    /** A chat's attached documents, and the indexes of its long ones. */
    private val chatDocuments =
        ChatDocuments(documents, LongDocumentIndexes(longDocuments))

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
            unnamedModel = { app.getString(R.string.chat_this_model) },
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

    private val devices = PhoneDevices(llamaBro, settings, scope)

    /** The memory budget and chips, as fits read them ([PhoneDevices.facts]). */
    suspend fun deviceFacts(): DeviceFacts = devices.facts()

    /** Reads the phone's facts in the background as the app starts ([PhoneDevices.readEarly]). */
    fun readDeviceFacts() = devices.readEarly()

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
private val logFailures =
    // the type only: a message or a stack trace can hold a path, a model's name or what was typed
    CoroutineExceptionHandler { _, e -> Log.e("AppContainer", "background work failed: ${e.javaClass.simpleName}") }
