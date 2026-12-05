package com.suhel.llamabro.demo.ui.shell

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.lifecycle.SavedStateHandle
import com.suhel.llamabro.demo.chat.FakeChatDao
import com.suhel.llamabro.demo.data.ChatRepository
import com.suhel.llamabro.demo.data.ChatSummary
import com.suhel.llamabro.demo.data.ImageStore
import com.suhel.llamabro.demo.data.MessageKind
import com.suhel.llamabro.demo.data.ModelSenses
import com.suhel.llamabro.demo.data.NewMessage
import com.suhel.llamabro.demo.data.SettingsRepository
import com.suhel.llamabro.demo.eventually
import com.suhel.llamabro.demo.models.Catalog
import com.suhel.llamabro.demo.models.DownloadFailure
import com.suhel.llamabro.demo.models.DownloadStatus
import com.suhel.llamabro.demo.models.FakeScheduler
import com.suhel.llamabro.demo.models.LibraryModel
import com.suhel.llamabro.demo.models.ModelRepository
import com.suhel.llamabro.demo.models.TestHub
import com.suhel.llamabro.demo.text.english
import com.suhel.llamabro.demo.text.uiText
import com.suhel.llamabro.demo.ui.keepAlive
import com.suhel.llamabro.demo.ui.models.FakeModelLibrary
import com.suhel.llamabro.demo.ui.shutDown
import com.suhel.llamabro.hub.HfModel
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.time.ZoneId
import java.time.ZoneOffset
import java.util.Locale

@OptIn(ExperimentalCoroutinesApi::class)
class ShellViewModelTest {
    @get:Rule val folder = TemporaryFolder()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val zone: ZoneId = ZoneOffset.UTC
    private val day = 24L * 3600 * 1000
    private val now = 1_800_000_000_000L // a fixed "now"
    private var clockNow = now

    private val dao = FakeChatDao()
    private val chats = ChatRepository(dao, ImageStore(File("/tmp/none")), { clockNow })
    private val settings by lazy {
        SettingsRepository(PreferenceDataStoreFactory.create(scope = scope) { File(folder.root, "s.preferences_pb") })
    }
    private val swift = "unsloth/Qwen3.5-0.8B-GGUF:Q4_K_M"

    private val main = UnconfinedTestDispatcher()

    @Before fun setUpMain() = Dispatchers.setMain(main)

    private val viewModels = mutableListOf<ShellViewModel>()
    private val collectors = CoroutineScope(Dispatchers.Unconfined)

    private val testHub = TestHub()

    @After fun stop() {
        shutDown(main, viewModels) {
            collectors.cancel()
            scope.cancel()
            testHub.close()
        }
    }

    private fun viewModel() =
        ShellViewModel(
            chats,
            settings,
            ModelRepository(testHub.hub, settings, FakeScheduler(), scope),
            { now },
            zone,
            SavedStateHandle(),
        ).also {
            viewModels += it
            it.chats.keepAlive(collectors)
            it.groups.keepAlive(collectors)
            it.modelCount.keepAlive(collectors)
            it.layout.keepAlive(collectors)
            it.theme.keepAlive(collectors)
            it.startsWithFirstRun.keepAlive(collectors)
        }

    private suspend fun chatAt(title: String, age: Long, last: String = "hi", fromUser: Boolean = true): Long {
        clockNow = now - age
        val first =
            NewMessage(
                if (fromUser) MessageKind.User else MessageKind.Assistant,
                last,
                modelKey = swift.takeIf { !fromUser },
            )
        val id = chats.createChat(swift, first).chatId
        chats.rename(id, title)
        return id
    }

    /** The first value [read] gives that is [ok]: the one checked, not a later read that may have moved on. */
    private suspend fun <T> awaitValue(read: () -> T, ok: (T) -> Boolean): T {
        var last = read()
        eventually("the view model's state") { read().also { last = it }.let(ok) }
        return last
    }

    private fun viewModelOver(hub: TestHub) =
        ShellViewModel(
            chats,
            settings,
            ModelRepository(hub.hub, settings, FakeScheduler(), scope),
            { now },
            zone,
            SavedStateHandle(),
        ).also {
            viewModels += it
            it.chats.keepAlive(collectors)
            it.groups.keepAlive(collectors)
            it.modelCount.keepAlive(collectors)
            it.layout.keepAlive(collectors)
            it.theme.keepAlive(collectors)
            it.startsWithFirstRun.keepAlive(collectors)
        }

    @Test fun startsOnFirstRunOnlyWhenNothingIsSeenAndNoModelIsOnThePhone() =
        runBlocking<Unit> {
            // one view model per launch, read until it has decided (the library scan is the hub's, off this thread)
            suspend fun launch() =
                viewModelOver(testHub).let { vm -> awaitValue({ vm.startsWithFirstRun.value }) { it != null } }
            assertEquals(true, launch())

            testHub.install(HfModel.parse(swift))
            assertEquals("a model on the phone is enough", false, launch())

            testHub.hub.delete(HfModel.parse(swift))
            settings.markFirstRunSeen()
            assertEquals("seen once is seen for good", false, launch())
        }

    @Test fun aModelThatCantChatStillStartsOnFirstRunByItsNameUntilItsHeaderIsRead() =
        runBlocking<Unit> {
            suspend fun launch() =
                viewModelOver(testHub).let { vm -> awaitValue({ vm.startsWithFirstRun.value }) { it != null } }
            testHub.install(HfModel.parse("nomic-ai/nomic-embed-text-v1.5-GGUF:Q8_0"))
            assertEquals("its name says it embeds", true, launch())

            val bge = HfModel.parse("someone/bge-large-en-v1.5-GGUF:Q8_0")
            testHub.install(bge)
            assertEquals("its header not read, its name says nothing", false, launch())
            settings.setSenses(
                bge.toString(),
                ModelSenses(thinks = false, sees = false, hears = false, chats = false),
            )
            assertEquals("its header says it can't chat", true, launch())

            testHub.install(HfModel.parse(swift))
            assertEquals("a chat model beside them", false, launch())
        }

    @Test fun theLibrarysEmbedderAloneStillStartsOnFirstRun() =
        runBlocking<Unit> {
            testHub.install(Catalog.embedder.key)
            val vm = viewModelOver(testHub)
            assertEquals(true, awaitValue({ vm.startsWithFirstRun.value }) { it != null })
        }

    @Test fun theModelCountIsUnknownUntilTheLibraryIsRead() =
        runBlocking<Unit> {
            // a drawer opened before the library's first read says nothing rather than "0", then the count
            val library = FakeModelLibrary().apply { shelf.value = null }
            val vm =
                ShellViewModel(chats, settings, library, { now }, zone, SavedStateHandle()).also {
                    viewModels += it
                    it.modelCount.keepAlive(collectors)
                }
            assertEquals(null, vm.modelCount.value)
            library.shelf.value = emptyList()
            assertEquals(ModelCount.OnPhone(0), awaitValue({ vm.modelCount.value }) { it != null })
            library.shelf.value =
                listOf(LibraryModel(HfModel.parse(swift), "Qwen3.5 0.8B", 1, lastUsed = null, isDefault = false))
            val one = ModelCount.OnPhone(1)
            assertEquals(one, awaitValue({ vm.modelCount.value }) { it == one })
        }

    @Test fun theCountLeavesOutTheLibrarysEmbedderAlone() =
        runBlocking<Unit> {
            fun on(key: String) = LibraryModel(HfModel.parse(key), key, 1, lastUsed = null, isDefault = false)
            val library = FakeModelLibrary().apply { shelf.value = listOf(on(Catalog.embedder.key.toString())) }
            val vm =
                ShellViewModel(chats, settings, library, { now }, zone, SavedStateHandle()).also {
                    viewModels += it
                    it.modelCount.keepAlive(collectors)
                }
            val none = ModelCount.OnPhone(0)
            assertEquals("the Models page lists none", none, awaitValue({ vm.modelCount.value }) { it != null })
            library.shelf.value =
                listOf(
                    on("${Catalog.embedder.key.repo}:F16"),
                    on(swift),
                    on("nomic-ai/nomic-embed-text-v1.5-GGUF:Q8_0"),
                )
            assertEquals(ModelCount.OnPhone(2), awaitValue({ vm.modelCount.value }) { it != none })
        }

    @Test fun theModelsRowSaysWhatIsTrueOfEveryMixOfDownloads() =
        runBlocking<Unit> {
            val library = FakeModelLibrary()
            val vm =
                ShellViewModel(chats, settings, library, { now }, zone, SavedStateHandle()).also {
                    viewModels += it
                    it.modelCount.keepAlive(collectors)
                }

            suspend fun says(what: String) =
                assertEquals(what, awaitValue({ vm.modelCount.value }) { it?.note?.english == what }?.note?.english)
            val first = HfModel.parse(swift)
            val second = HfModel.parse("someone/other-GGUF:Q4_K_M")
            val arriving = DownloadStatus.Downloading(1, 10, null, null)

            // the Library's embedder is never counted, arriving or landed
            library.status(Catalog.embedder.key).value = arriving
            library.queue.value = listOf(Catalog.embedder.key)
            says("0 on this phone")

            library.queue.value = listOf(Catalog.embedder.key, first, second)
            says("0 on this phone")
            library.status(first).value = arriving
            says("1 downloading")
            library.status(second).value = arriving
            says("2 downloading")
            library.status(first).value = DownloadStatus.Partial(1, 10)
            says("1 downloading")
            library.status(second).value =
                DownloadStatus.Failed(DownloadFailure(DownloadFailure.Kind.Unauthorized, retryable = false))
            says("0 on this phone")

            // landed, a moment before the library lists it, then listed: one model, also beside an arriving one
            library.status(first).value = DownloadStatus.Complete
            library.status(second).value = arriving
            says("1 on this phone")
            library.shelf.value = listOf(LibraryModel(first, "Qwen3.5 0.8B", 1, lastUsed = null, isDefault = false))
            says("1 on this phone")
            library.queue.value = listOf(second)
            says("1 on this phone")
        }

    @Test fun chatsAreGroupedByDay() =
        runBlocking<Unit> {
            chatAt("today", 1_000)
            chatAt("this week", 3 * day)
            chatAt("earlier", 20 * day)
            val vm = viewModel()
            val groups = awaitValue({ vm.groups.value }) { it.size == 3 }
            assertEquals(listOf("Today", "This week", "Earlier"), groups.map { uiText(it.group.label).english })
            assertEquals(listOf("today"), groups[0].chats.map { it.title })
            assertEquals(listOf("earlier"), groups[2].chats.map { it.title })
        }

    @Test fun searchFilters() =
        runBlocking<Unit> {
            chatAt("Portfolio bio", 1_000, last = "write my bio")
            chatAt("Trip plan", 2_000, last = "three days in Lisbon")
            val vm = viewModel()
            awaitValue({ vm.chats.value }) { it.size == 2 }
            vm.search("lisbon")
            assertEquals(listOf("Trip plan"), awaitValue({ vm.chats.value }) { it.size == 1 }.map { it.title })
            vm.search("")
            awaitValue<List<ChatSummary>>({ vm.chats.value }) { it.size == 2 }
        }

    @Test fun chatRowPreviewPrefixesTheSender() {
        fun summary(last: String, fromUser: Boolean, model: String = swift) =
            ChatSummary(1, "t", now, model, last, fromUser)
        assertEquals(
            "Qwen3.5 0.8B: Here's a tighter version",
            ChatListFormat.preview(summary("Here's a tighter version", false)).english,
        )
        assertEquals(
            "You: what about the intro?",
            ChatListFormat.preview(summary("what about the intro?", true)).english,
        )
        assertEquals("You: Image", ChatListFormat.preview(summary("Image", true)).english)
        assertEquals("Q", ChatListFormat.avatarLetter(swift))
    }

    @Test fun aReplyWithNoTextSaysStoppedOnlyWhenItWasStopped() {
        fun summary(stopped: Boolean, empty: Boolean = false) =
            ChatSummary(1, "t", now, swift, "", false, lastStopped = stopped, isEmpty = empty)
        assertEquals("Qwen3.5 0.8B: Stopped", ChatListFormat.preview(summary(stopped = true)).english)
        // still streaming or failed with no text: no claim; an empty chat has no preview at all
        assertEquals("Qwen3.5 0.8B: ", ChatListFormat.preview(summary(stopped = false)).english)
        assertEquals("", ChatListFormat.preview(summary(stopped = false, empty = true)).english)
    }

    @Test fun rowTimeIsTimeTodayWeekdayThisWeekElseDate() {
        val us = Locale.US
        // today: a clock time; this week: a weekday; else: day and month
        assertTrue(ChatListFormat.rowTime(now - 1_000, now, zone, us).contains(":"))
        assertTrue(ChatListFormat.rowTime(now - 3 * day, now, zone, us).matches(Regex("[A-Z][a-z]{2}")))
        assertTrue(ChatListFormat.rowTime(now - 20 * day, now, zone, us).matches(Regex("\\d{1,2} [A-Z][a-z]{2}")))
    }

    @Test fun renameAndDeleteWork() =
        runBlocking<Unit> {
            val id = chatAt("old", 1_000)
            val vm = viewModel()
            awaitValue({ vm.chats.value }) { it.size == 1 }
            vm.rename(id, "  renamed ")
            awaitValue({ vm.chats.value }) { it.firstOrNull()?.title == "renamed" }
            vm.rename(id, "   ") // blank is ignored
            vm.delete(id)
            awaitValue<List<ChatSummary>>({ vm.chats.value }) { it.isEmpty() }
        }

    @Test fun theSearchSurvivesProcessDeath() {
        val saved = SavedStateHandle()
        val models = ModelRepository(testHub.hub, settings, FakeScheduler(), scope)
        val vm = ShellViewModel(chats, settings, models, { now }, zone, saved).also { viewModels += it }
        vm.search("rain")
        val restored = SavedStateHandle(saved.keys().associateWith { saved.get<Any?>(it) })
        val again = ShellViewModel(chats, settings, models, { now }, zone, restored).also { viewModels += it }
        assertEquals("rain", again.searchText.value)
    }
}
