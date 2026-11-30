package com.suhel.llamabro.demo.ui.shell

import android.content.ContextWrapper
import androidx.activity.ComponentActivity
import androidx.compose.material3.Text
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.lifecycle.SavedStateHandle
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.suhel.llamabro.demo.chat.ChatEngine
import com.suhel.llamabro.demo.chat.FakeChatDao
import com.suhel.llamabro.demo.chat.ModelHost
import com.suhel.llamabro.demo.chat.ModelMemory
import com.suhel.llamabro.demo.chat.SamplingStore
import com.suhel.llamabro.demo.data.AppLayout
import com.suhel.llamabro.demo.data.ChatRepository
import com.suhel.llamabro.demo.data.ImageStore
import com.suhel.llamabro.demo.data.SettingsRepository
import com.suhel.llamabro.demo.data.TokenStore
import com.suhel.llamabro.demo.models.DeviceFacts
import com.suhel.llamabro.demo.models.FakeScheduler
import com.suhel.llamabro.demo.models.FitView
import com.suhel.llamabro.demo.models.ModelRepository
import com.suhel.llamabro.demo.models.SizeTier
import com.suhel.llamabro.demo.models.TestHub
import com.suhel.llamabro.demo.models.installedModel
import com.suhel.llamabro.demo.tearDown
import com.suhel.llamabro.demo.ui.Screens
import com.suhel.llamabro.demo.ui.chat.MessageStyle
import com.suhel.llamabro.demo.ui.models.FakeHubSearch
import com.suhel.llamabro.demo.ui.models.ModelEntry
import com.suhel.llamabro.demo.ui.models.ModelsViewModel
import com.suhel.llamabro.demo.ui.settings.SettingsViewModel
import com.suhel.llamabro.hub.HfModel
import com.suhel.llamabro.testing.FakeLlamaBro
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.time.ZoneOffset

/**
 * Deleting the chat on screen from its own menu (D224): a new chat takes its place in both layouts, as when it is
 * deleted from the drawer, and Back never reaches the deleted one. The shell is the app's; the chat's screen only
 * says which chat it was given.
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35], qualifiers = "w411dp-h891dp")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class OpenChatDeleteTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()

    @get:Rule val folder = TemporaryFolder()

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val testHub = TestHub()
    private val settings by lazy {
        SettingsRepository(PreferenceDataStoreFactory.create(scope = scope) { File(folder.root, "s.preferences_pb") })
    }
    private val chats by lazy { ChatRepository(FakeChatDao(), ImageStore(File(folder.root, "images")), { NOW }) }
    private val host by lazy { ModelHost(FakeLlamaBro().llamaBro, { testHub.hub.installedModel(it) }, scope) }
    private val models by lazy { ModelRepository(testHub.hub, settings, FakeScheduler(), scope, host) }
    private val engine by lazy { ChatEngine(chats, host, models, settings, { NOW }, scope) }
    private val deleted = mutableListOf<Long>()
    private lateinit var chrome: ChatChrome

    @After fun stop() =
        tearDown(host) {
            scope.cancel()
            testHub.close()
        }

    private val screens =
        object : Screens {
            override fun shellViewModel(saved: SavedStateHandle) =
                ShellViewModel(chats, settings, models, { NOW }, savedState = saved, deleteChat = { deleted += it })

            override fun settingsViewModel() =
                SettingsViewModel(
                    settings,
                    TokenStore(ContextWrapper(null), File(folder.root, "token.bin")),
                    models,
                    ModelMemory(host, engine),
                    SamplingStore(settings, chats),
                )

            override fun modelsViewModel(initialQuery: String, initialIntro: Boolean?, saved: SavedStateHandle) =
                ModelsViewModel(
                    hub = FakeHubSearch(),
                    models = models,
                    facts = { DeviceFacts.Fallback },
                    freeBytes = { 0 },
                    firstRunSeen = MutableStateFlow(true),
                    initialQuery = initialQuery,
                    clock = { NOW },
                    zone = ZoneOffset.UTC,
                    io = Dispatchers.IO,
                    savedState = saved,
                )

            override fun modelSheetViewModel(
                row: ModelEntry,
                onExactFit: (FitView) -> Unit,
                startTier: SizeTier?,
            ): Nothing = error("not shown")

            override fun serverViewModel(): Nothing = error("not shown")

            override fun libraryViewModel(): Nothing = error("not shown")

            override fun switcherViewModel(handle: ChatEngine.ChatHandle): Nothing = error("not shown")

            override fun chatSamplingViewModel(chatId: Long, key: HfModel): Nothing = error("not shown")

            override fun chatViewModel(
                chatId: Long,
                startModel: HfModel?,
                styles: Flow<MessageStyle>?,
                saved: SavedStateHandle,
            ): Nothing = error("not shown")
        }

    private fun start(layout: AppLayout): Long {
        val id =
            runBlocking {
                settings.markFirstRunSeen()
                settings.setLayout(layout)
                chats.createChat("unsloth/Qwen3.5-0.8B-GGUF:Q4_K_M").also { chats.rename(it, "Trip plan") }
            }
        rule.setContent {
            AppShell(screens, chatScreen = { chatId, itsChrome ->
                chrome = itsChrome
                Text("chat $chatId")
            })
        }
        return id
    }

    private fun see(text: String) {
        rule.waitUntil(WAIT) { rule.onAllNodes(hasText(text)).fetchSemanticsNodes().isNotEmpty() }
        rule.onNodeWithText(text).assertIsDisplayed()
    }

    private fun back() {
        rule.runOnUiThread { rule.activity.onBackPressedDispatcher.onBackPressed() }
        rule.waitForIdle()
    }

    private fun onChat(action: ChatChrome.() -> Unit) {
        rule.runOnUiThread { chrome.action() }
        rule.waitForIdle()
    }

    private fun assertGone(id: Long) = rule.onNodeWithText("chat $id").assertDoesNotExist()

    @Test fun inTheSidebarANewChatTakesItsPlaceAndBackLeavesTheApp() {
        val id = start(AppLayout.Sidebar)
        see("chat 0")
        onChat { onMenu() }
        rule.waitUntil(WAIT) { rule.onAllNodes(inDrawer("Trip plan")).fetchSemanticsNodes().isNotEmpty() }
        rule.onNode(inDrawer("Trip plan")).performClick()
        see("chat $id")

        onChat { onDelete(id) }
        see("chat 0")
        assertGone(id)
        assertEquals(listOf(id), deleted)
        assertEquals("nothing is under the new chat", false, hasBack())
    }

    @Test fun inChatListANewChatTakesItsPlaceAndBackIsTheList() {
        val id = start(AppLayout.ChatList)
        see("Trip plan")
        rule.onNodeWithText("Trip plan").performClick()
        see("chat $id")

        onChat { onDelete(id) }
        see("chat 0")
        assertGone(id)
        assertEquals(listOf(id), deleted)
        back()
        see("Search chats")
        assertGone(id)
    }

    @Test fun inChatListBackReachesNoOtherCopyOfTheDeletedChat() {
        val id = start(AppLayout.ChatList)
        see("Trip plan")
        rule.onNodeWithText("Trip plan").performClick()
        see("chat $id")
        // from the chat to Models, whose tabs lead to the list and to the same chat again: two of it, one under another
        onChat { onGetModels() }
        rule.waitUntil(WAIT) { rule.onAllNodes(hasText("Chats")).fetchSemanticsNodes().isNotEmpty() }
        rule.onNodeWithText("Chats").performClick()
        see("Trip plan")
        rule.onNodeWithText("Trip plan").performClick()
        see("chat $id")

        onChat { onDelete(id) }
        see("chat 0")
        back()
        see("Search chats")
        assertEquals("nothing is under the list", false, hasBack())
    }

    @Test fun aNewChatThatWasStoredIsDeletedAsAnyOther() {
        val id = start(AppLayout.ChatList)
        see("Trip plan")
        rule.onNodeWithText("New chat").performClick()
        see("chat 0")
        // its route still says 0, and its screen knows the id it got
        onChat { onChatResolved(id) }
        val before = chrome
        onChat { onDelete(id) }
        see("chat 0")
        assertEquals(listOf(id), deleted)
        assertEquals("another chat's screen", false, before === chrome)
        back()
        see("Search chats")
    }

    private fun inDrawer(text: String) = hasText(text) and hasAnyAncestor(hasTestTag("drawer"))

    private fun hasBack(): Boolean = rule.runOnUiThread { rule.activity.onBackPressedDispatcher.hasEnabledCallbacks() }

    private companion object {
        const val NOW = 1_800_000_000_000L
        const val WAIT = 10_000L
    }
}
