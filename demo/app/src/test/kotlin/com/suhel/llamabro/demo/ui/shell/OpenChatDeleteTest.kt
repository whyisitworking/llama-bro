package com.suhel.llamabro.demo.ui.shell

import android.content.ContextWrapper
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.Text
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTouchInput
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.suhel.llamabro.demo.chat.ChatEngine
import com.suhel.llamabro.demo.chat.FakeChatDao
import com.suhel.llamabro.demo.chat.ModelHost
import com.suhel.llamabro.demo.chat.ModelMemory
import com.suhel.llamabro.demo.chat.SamplingStore
import com.suhel.llamabro.demo.data.AppLayout
import com.suhel.llamabro.demo.data.ChatRepository
import com.suhel.llamabro.demo.data.ImageStore
import com.suhel.llamabro.demo.data.MessageKind
import com.suhel.llamabro.demo.data.NewMessage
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
import org.junit.Assert.assertSame
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.time.ZoneOffset

/**
 * Deleting a chat, from its own menu or with a long press in a list (D224): a new chat takes the place of the one on
 * screen, in both layouts, and Back never reaches a deleted one. The tabs never stack their pages, so no chat is ever
 * under the list. The shell is the app's; the chat's screen only says which chat it was given.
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

    /** Each route's latest view model, in its page as the app's are. */
    private val kept = mutableMapOf<Long, Kept>()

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

            override fun downloadsViewModel(): Nothing = error("not shown")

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

    private suspend fun storedChat(title: String): Long =
        chats.createChat(MODEL, NewMessage(MessageKind.User, "a question")).chatId.also { chats.rename(it, title) }

    private fun start(layout: AppLayout, others: Int = 0): Long {
        val id =
            runBlocking {
                settings.markFirstRunSeen()
                settings.setLayout(layout)
                val id = storedChat("Trip plan")
                for (n in 1..others) storedChat("Chat $n")
                id
            }
        rule.setContent {
            AppShell(screens, chatScreen = { chatId, itsChrome ->
                chrome = itsChrome
                kept[chatId] = viewModel<Kept>()
                Column {
                    Text("chat $chatId")
                    Text(itsChrome.layout.name)
                }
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

    private fun seeModels() {
        rule.waitUntil(WAIT) { rule.onAllNodes(hasText("Search models")).fetchSemanticsNodes().isNotEmpty() }
    }

    /** From Models to the list, with the tabs. */
    private fun toChats() {
        seeModels()
        tab("Chats")
        see("Search chats")
    }

    private fun tab(name: String) {
        val tab = hasText(name) and hasClickAction()
        rule.waitUntil(WAIT) { rule.onAllNodes(tab).fetchSemanticsNodes().isNotEmpty() }
        rule.onNode(tab).performClick()
    }

    private fun switchTo(layout: AppLayout) {
        val before = chrome.layout.name
        runBlocking { settings.setLayout(layout) }
        rule.waitUntil(WAIT) { rule.onAllNodes(hasText(before)).fetchSemanticsNodes().isEmpty() }
        see(layout.name)
    }

    private fun find(title: String) {
        see("Search chats")
        rule.onNodeWithTag("chat_list").performScrollToNode(hasText(title))
        rule.waitForIdle()
    }

    /** A long press on the chat, Delete, and the question's Delete. */
    private fun delete(title: String, inDrawer: Boolean) {
        val row = if (inDrawer) inDrawer(title) else hasText(title)
        rule.waitUntil(WAIT) { rule.onAllNodes(row).fetchSemanticsNodes().isNotEmpty() }
        rule.onNode(row).performTouchInput { longClick() }
        see("Delete")
        rule.onNodeWithText("Delete").performClick()
        see("Delete “$title”?")
        rule.mainClock.advanceTimeBy(PAST_A_DOUBLE_TAP)
        rule.onNodeWithText("Delete").performClick()
        rule.waitUntil(WAIT) { rule.onAllNodes(hasText("Delete “$title”?")).fetchSemanticsNodes().isEmpty() }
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
        // from the chat to Models, whose tabs lead to the list and to the same chat again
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

    @Test fun inChatListALongPressTakesAChatOutOfTheHistoryAndKeepsTheListAsItWas() {
        val id = start(AppLayout.ChatList, others = 30) + 15
        find("Chat 15")
        rule.onNodeWithText("Chat 15").performClick()
        see("chat $id")
        onChat { onGetModels() }
        toChats()
        find("Chat 15")
        val top = rule.onNodeWithText("Chat 15").getBoundsInRoot().top
        delete("Chat 15", inDrawer = false)
        assertEquals("the list hasn't moved", top, rule.onNodeWithText("Chat 15").getBoundsInRoot().top)
        assertGone(id)
        assertEquals("nothing is under the list", false, hasBack())
    }

    @Test fun inChatListALongPressFindsAChatOpenedAsANewOne() {
        val id = start(AppLayout.ChatList)
        see("Trip plan")
        rule.onNodeWithText("New chat").performClick()
        see("chat 0")
        onChat { onChatResolved(id) }
        onChat { onGetModels() }
        toChats()
        delete("Trip plan", inDrawer = false)
        assertEquals("nothing is under the list", false, hasBack())
    }

    @Test fun theSidebarTakesOutTheCopiesChatListLeftUnderTheOpenChat() {
        val id = start(AppLayout.ChatList)
        see("Trip plan")
        rule.onNodeWithText("Trip plan").performClick()
        see("chat $id")
        onChat { onGetModels() }
        toChats()
        rule.onNodeWithText("Trip plan").performClick()
        see("chat $id")
        switchTo(AppLayout.Sidebar)
        onChat { onMenu() }
        delete("Trip plan", inDrawer = true)
        see("chat 0")
        // the history is left one screen at a time, and none of it is the deleted chat
        repeat(MOST_BACKS) {
            assertGone(id)
            if (hasBack()) back()
        }
        assertEquals("the app is left in the end", false, hasBack())
    }

    @Test fun theTabsSwitchPagesAndBackFromAnyIsTheList() {
        start(AppLayout.ChatList)
        see("Trip plan")
        tab("Models")
        seeModels()
        tab("Settings")
        see("Appearance")
        tab("Models")
        seeModels()
        back()
        see("Search chats")
        assertEquals("nothing is under the list", false, hasBack())
    }

    @Test fun aTabLeavesTheListWhereItWas() {
        start(AppLayout.ChatList, others = 30)
        find("Chat 15")
        val top = rule.onNodeWithText("Chat 15").getBoundsInRoot().top
        tab("Models")
        seeModels()
        back()
        see("Chat 15")
        assertEquals("the list hasn't moved", top, rule.onNodeWithText("Chat 15").getBoundsInRoot().top)
    }

    @Test fun theTabsLeaveAPageUnderSidebarForTheList() {
        val id = start(AppLayout.Sidebar)
        see("chat 0")
        onChat { onChatResolved(id) }
        onChat { onGetModels() }
        seeModels()
        runBlocking { settings.setLayout(AppLayout.ChatList) }
        toChats()
        assertEquals("the chat isn't under the list", false, hasBack())
    }

    @Test fun deletingTheOpenChatLeavesTheOneUnderItAsItWas() {
        val id = start(AppLayout.ChatList, others = 1)
        see("Chat 1")
        rule.onNodeWithText("Chat 1").performClick()
        see("chat ${id + 1}")
        val before = kept.getValue(id + 1)
        onChat { onNewChat() }
        see("chat 0")
        onChat { onChatResolved(id) }
        onChat { onDelete(id) }
        see("chat 0")
        back()
        see("chat ${id + 1}")
        assertSame("its screen was never made anew", before, kept.getValue(id + 1))
        assertEquals("nor cleared", false, before.cleared)
        back()
        see("Search chats")
    }

    @Test fun deletingTheOnlyScreenInChatListPutsTheNewChatOverTheList() {
        val id = start(AppLayout.Sidebar)
        see("chat 0")
        onChat { onChatResolved(id) }
        switchTo(AppLayout.ChatList)
        onChat { onDelete(id) }
        see("chat 0")
        back()
        see("Search chats")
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

    class Kept : ViewModel() {
        var cleared = false
            private set

        override fun onCleared() {
            cleared = true
        }
    }

    private companion object {
        const val NOW = 1_800_000_000_000L
        const val WAIT = 10_000L
        const val MODEL = "unsloth/Qwen3.5-0.8B-GGUF:Q4_K_M"

        /** More than the history ever holds in these tests. */
        const val MOST_BACKS = 6

        /** Longer than a double tap can take: the question ignores a touch before that. */
        const val PAST_A_DOUBLE_TAP = 500L
    }
}
