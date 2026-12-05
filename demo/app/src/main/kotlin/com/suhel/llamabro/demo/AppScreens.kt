package com.suhel.llamabro.demo

import android.graphics.BitmapFactory
import android.net.Uri
import android.os.PowerManager
import android.os.StatFs
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.lifecycle.SavedStateHandle
import com.suhel.llamabro.Model
import com.suhel.llamabro.demo.audio.MediaVoicePlayer
import com.suhel.llamabro.demo.audio.VoiceRecorder
import com.suhel.llamabro.demo.chat.ChatEngine
import com.suhel.llamabro.demo.chat.ChatServing
import com.suhel.llamabro.demo.chat.FormReplyReporter
import com.suhel.llamabro.demo.chat.VoiceChat
import com.suhel.llamabro.demo.library.PagesRead
import com.suhel.llamabro.demo.models.Catalog
import com.suhel.llamabro.demo.models.FitView
import com.suhel.llamabro.demo.models.SizeTier
import com.suhel.llamabro.demo.models.connection
import com.suhel.llamabro.demo.server.thermalReadings
import com.suhel.llamabro.demo.ui.Screens
import com.suhel.llamabro.demo.ui.chat.ChatAudio
import com.suhel.llamabro.demo.ui.chat.ChatSamplingViewModel
import com.suhel.llamabro.demo.ui.chat.ChatViewModel
import com.suhel.llamabro.demo.ui.chat.DraftFiles
import com.suhel.llamabro.demo.ui.chat.MessageStyle
import com.suhel.llamabro.demo.ui.chat.SwitcherViewModel
import com.suhel.llamabro.demo.ui.chat.messageStyle
import com.suhel.llamabro.demo.ui.library.LibraryViewModel
import com.suhel.llamabro.demo.ui.models.DownloadsViewModel
import com.suhel.llamabro.demo.ui.models.ModelEntry
import com.suhel.llamabro.demo.ui.models.ModelSheetViewModel
import com.suhel.llamabro.demo.ui.models.ModelsViewModel
import com.suhel.llamabro.demo.ui.server.PhoneFacts
import com.suhel.llamabro.demo.ui.server.ServerViewModel
import com.suhel.llamabro.demo.ui.settings.SettingsViewModel
import com.suhel.llamabro.demo.ui.shell.ShellViewModel
import com.suhel.llamabro.demo.voice.Dictation
import com.suhel.llamabro.demo.voice.VoiceConversation
import com.suhel.llamabro.hub.HfModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import java.io.File

/**
 * The screens' view models (see [Screens]), made from the app's parts in [c]: the container builds the parts once,
 * and this makes a view model for each screen that asks, with the adapters a screen's view model reads through.
 */
internal class AppScreens(private val c: AppContainer) : Screens {
    /** Server mode as the Server page drives it. */
    private val serverControl = ServerModeControl(c.server, c.serverKey)

    /** The Library's embedder as the page drives it, with its download from the models' library. */
    private val embedderControl = EmbedderDownloadControl(c.models, c.embedders)

    /** The library as the Library page drives it. */
    private val libraryControl = RepositoryLibraryControl(c.library, c.importer)

    override fun shellViewModel(saved: SavedStateHandle) =
        ShellViewModel(
            c.chats,
            c.settings,
            c.models,
            savedState = saved,
            deleteChat = { c.engine.delete(it) },
            serving = c.server.served.map { it != null },
        )

    override fun settingsViewModel() =
        SettingsViewModel(c.settings, c.tokenStore, c.models, c.memory, c.sampling, c.appScope, c::deviceFacts)

    override fun downloadsViewModel() =
        DownloadsViewModel(
            c.models,
            c.settings.arrivedDownloads,
            c.settings::seeArrived,
            connection(c.app),
            Dispatchers.IO,
        ) {
            StatFs(c.app.filesDir.path).availableBytes
        }

    override fun modelsViewModel(initialQuery: String, initialIntro: Boolean?, saved: SavedStateHandle) =
        ModelsViewModel(
            hub = c.hubCache,
            models = c.models,
            facts = c::deviceFacts,
            freeBytes = { StatFs(c.app.filesDir.path).availableBytes },
            firstRunSeen = c.settings.settings.map { it.seenFirstRun },
            markFirstRunSeen = c.settings::markFirstRunSeen,
            useForNewChats = { key ->
                // as first run's Get did: new chats use the model, and one opens on it
                c.settings.setLastModel(key.toString())
            },
            initialQuery = initialQuery,
            initialIntro = initialIntro,
            io = Dispatchers.IO,
            asksForNotifications = c.asksForNotifications,
            savedState = saved,
            searchFilters =
                c.settings.settings
                    .map { it.searchFilters }
                    .distinctUntilChanged(),
            saveSearchFilters = c.settings::updateSearchFilters,
            remover = c.modelRemover,
        )

    override fun modelSheetViewModel(row: ModelEntry, onExactFit: (FitView) -> Unit, startTier: SizeTier?) =
        ModelSheetViewModel(
            row,
            c.hubCache,
            c.models,
            c::deviceFacts,
            onExactFit = onExactFit,
            startTier = startTier,
            asksForNotifications = c.asksForNotifications,
            related = c.discovery::related,
            remover = c.modelRemover,
            pinDefault = c.settings::pinDefault,
            background = c.appScope,
        )

    override fun serverViewModel() =
        ServerViewModel(
            serverControl,
            c.models.library,
            PhoneFacts(
                c.network.addresses,
                c.network.charging,
                // read while the page shows, off the main thread: each read is a call into the system
                thermalReadings(c.app.getSystemService(PowerManager::class.java)).flowOn(Dispatchers.Default),
            ),
            c.appScope,
        )

    override fun libraryViewModel() =
        LibraryViewModel(
            libraryControl,
            embedderControl,
            Catalog.embedder.realName,
            Catalog.embedder.modelBytes,
            c.appScope,
        )

    override fun switcherViewModel(handle: ChatEngine.ChatHandle) =
        SwitcherViewModel(
            library = c.models.library,
            // the estimates follow the chip chosen in Settings › Processor (D72), which the other pane can change
            // meanwhile
            facts =
                c.settings.settings
                    .map { it.chip }
                    .distinctUntilChanged()
                    .map { c.deviceFacts() },
            inMemory = c.memory.inMemory,
            replying = c.memory.replying,
            chatId = handle.chatId,
            chatSampling = c.chats::sampling,
            pinDefault = c.settings::pinDefault,
            unloadModel = { c.memory.unload() },
            background = c.appScope,
        )

    override fun chatSamplingViewModel(chatId: Long, key: HfModel) =
        ChatSamplingViewModel(
            layers = c.sampling.chat(key, chatId),
            setKnob = { knob, value -> c.sampling.setChat(chatId, knob, value) },
            resetAll = { c.sampling.resetChat(chatId) },
            background = c.appScope,
        )

    override fun chatViewModel(
        chatId: Long,
        startModel: HfModel?,
        styles: Flow<MessageStyle>?,
        saved: SavedStateHandle,
    ) = ChatViewModel(
        c.engine.open(chatId, ChatViewModel.newChatChoices(saved, startModel)),
        styles ?: c.settings.settings.map { it.layout.messageStyle() },
        saveImage = { c.images.save(it, c.app.contentResolver) },
        draftThumbnail = { draftThumbnail(c.images.draftFile(it)) },
        discardImages = { c.images.deleteDrafts(it) },
        draftPictureExists = { c.images.draftFile(it).exists() },
        clock = c.clock,
        titles = { id ->
            if (id == 0L) emptyFlow() else c.chats.chats().map { all -> all.firstOrNull { it.id == id }?.title }
        },
        savedState = saved,
        background = c.appScope,
        audio = chatAudio(),
        servingMode = ChatServing({ c.server.served.value }, c.server::blocksSwitch, c.server::stop),
        // a chat's own document is named by its file, a library's by its id
        documentText = { id -> chatDocumentText(id) ?: c.chatLibrary.documentText(id) },
        draftFiles = draftFiles,
        embedder = embedderControl,
        reporter = FormReplyReporter(appVersion()),
    )

    // the version the About screen shows: what a report says it came from
    private fun appVersion(): String =
        runCatching {
            c.app.packageManager
                .getPackageInfo(c.app.packageName, 0)
                .versionName
        }.getOrNull() ?: "dev"

    private suspend fun chatDocumentText(id: String): String? =
        withContext(Dispatchers.IO) {
            c.documents
                .file(id)
                .takeIf { '/' !in id && it.isFile }
                ?.let { runCatching { it.readText() }.getOrNull() }
        }

    private val draftFiles =
        object : DraftFiles {
            override suspend fun nameOf(uri: Uri) = c.importer.nameOf(uri)

            override suspend fun read(uri: Uri, onPage: suspend (PagesRead) -> Unit) = c.importer.read(uri, onPage)

            override suspend fun save(text: String) = c.documents.save(text)

            override suspend fun discard(file: String) = c.documents.deleteDraft(file)

            override fun exists(file: String) = c.documents.draftFile(file).exists()
        }

    /**
     * The chat's audio features: the recorder, the player, voice mode, dictation and read-aloud (D76, D100, D140,
     * D141).
     */
    private fun chatAudio() =
        ChatAudio(
            recorder = VoiceRecorder(c.audio, c.microphone, c.appScope),
            player = MediaVoicePlayer(c.appScope),
            voiceModeStart = ::voiceConversation,
            dictationStart = ::dictation,
            dictationLanguage = {
                c.settings.settings
                    .first()
                    .voice.dictationLanguage
            },
            speech = c.speech,
            chosenVoice = {
                c.settings.settings
                    .first()
                    .voice.name
            },
        )

    private fun voiceConversation(chat: VoiceChat): VoiceConversation {
        val focus = c.voiceFocus()
        return VoiceConversation(
            chat.append,
            chat.key,
            chat.name,
            { slots, limit -> c.engine.holdModel(chat.key, chat.name, slots, limit) },
            c.settings,
            c.chats,
            c.audio,
            { c.voiceMicrophone(focus) },
            { c.voiceSpeech(it, focus) },
            c.appScope,
            Dispatchers.Main.immediate,
            clock = c.clock,
            focus = focus,
        )
    }

    /** A dictation over [model] (D140): the microphone into a new recording in app storage, in [language]. */
    private fun dictation(model: Model, language: String?) =
        Dictation(model, c.microphone, c.audio.file(c.audio.newName()), c.appScope, language)
}

/** A draft picture, downscaled once more for its 64 dp preview (the saved one is at most 1024 px). */
private fun draftThumbnail(file: File): ImageBitmap? {
    val options = BitmapFactory.Options().apply { inSampleSize = 2 } // half of 1024 px is sharp for 64 dp
    return BitmapFactory.decodeFile(file.path, options)?.asImageBitmap()
}
