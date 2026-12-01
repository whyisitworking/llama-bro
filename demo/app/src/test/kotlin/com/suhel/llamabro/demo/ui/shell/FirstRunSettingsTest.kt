package com.suhel.llamabro.demo.ui.shell

import android.content.ContextWrapper
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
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
import com.suhel.llamabro.demo.ui.chat.ChatSamplingViewModel
import com.suhel.llamabro.demo.ui.chat.ChatViewModel
import com.suhel.llamabro.demo.ui.chat.MessageStyle
import com.suhel.llamabro.demo.ui.chat.SwitcherViewModel
import com.suhel.llamabro.demo.ui.library.LibraryViewModel
import com.suhel.llamabro.demo.ui.models.FakeHubSearch
import com.suhel.llamabro.demo.ui.models.MODELS_INTRO
import com.suhel.llamabro.demo.ui.models.MODELS_SETTINGS
import com.suhel.llamabro.demo.ui.models.ModelEntry
import com.suhel.llamabro.demo.ui.models.ModelSheetViewModel
import com.suhel.llamabro.demo.ui.models.ModelsViewModel
import com.suhel.llamabro.demo.ui.server.ServerViewModel
import com.suhel.llamabro.demo.ui.settings.SettingsViewModel
import com.suhel.llamabro.hub.HfModel
import com.suhel.llamabro.testing.FakeLlamaBro
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.time.ZoneOffset
import kotlin.coroutines.EmptyCoroutineContext

/**
 * First run's way to Settings, through the app's own shell and navigation: Models is the first page, with no Back. In
 * Sidebar it offers Settings in its top bar, and Back from there returns to it; in Chat list Settings is a tab.
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35], qualifiers = "w360dp-h780dp")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class FirstRunSettingsTest {
    @get:Rule(order = 0)
    val folder = TemporaryFolder()

    @get:Rule(order = 1)
    val rule = createAndroidComposeRule<ComponentActivity>()

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val testHub = TestHub()
    private val fake = FakeLlamaBro()
    private val settings by lazy {
        SettingsRepository(PreferenceDataStoreFactory.create(scope = scope) { File(folder.root, "s.preferences_pb") })
    }
    private val chats by lazy { ChatRepository(FakeChatDao(), ImageStore(File(folder.root, "images")), { 1_000L }) }
    private val host by lazy { ModelHost(fake.llamaBro, { testHub.hub.installedModel(it) }, scope) }
    private val models by lazy { ModelRepository(testHub.hub, settings, FakeScheduler(), scope, host) }
    private val engine by lazy { ChatEngine(chats, host, models, settings, { 1_000L }, scope) }

    @After fun stop() {
        rule.runOnUiThread { rule.activity.viewModelStore.clear() }
        tearDown(host) {
            scope.cancel()
            testHub.close()
        }
    }

    @Test fun theSidebarsFirstRunReachesSettingsAndBack() {
        firstRun(AppLayout.Sidebar)
        rule.onNodeWithTag(MODELS_SETTINGS).performClick()
        waitFor("Appearance")
        rule.runOnUiThread { rule.activity.onBackPressedDispatcher.onBackPressed() }
        waitFor(MODELS_INTRO)
        rule.onNodeWithTag(MODELS_SETTINGS).assertExists()
    }

    @Test fun theChatListsFirstRunReachesSettingsByItsTabAlone() {
        firstRun(AppLayout.ChatList)
        rule.onNodeWithTag(MODELS_SETTINGS).assertDoesNotExist()
        rule.onNodeWithText("Settings").performClick()
        waitFor("Appearance")
    }

    private fun firstRun(layout: AppLayout) {
        runBlocking { settings.setLayout(layout) }
        rule.setContent { AppShell(FirstRunScreens()) }
        waitFor(MODELS_INTRO)
        rule.onNode(hasContentDescription("Back")).assertDoesNotExist()
    }

    private fun waitFor(text: String) =
        rule.waitUntil(WAIT_MILLIS) { rule.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty() }

    /** The view models the shell, Models and Settings take; the other screens aren't opened. */
    private inner class FirstRunScreens : Screens {
        override fun shellViewModel(saved: SavedStateHandle) =
            ShellViewModel(chats, settings, models, savedState = saved)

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
                freeBytes = { 120_000_000_000L },
                firstRunSeen = settings.settings.map { it.seenFirstRun },
                initialIntro = initialIntro,
                clock = { 0L },
                zone = ZoneOffset.UTC,
                io = EmptyCoroutineContext,
                savedState = saved,
            )

        override fun modelSheetViewModel(
            row: ModelEntry,
            onExactFit: (FitView) -> Unit,
            startTier: SizeTier?,
        ): ModelSheetViewModel = notOpened()

        override fun downloadsViewModel(): Nothing = error("not shown")

        override fun serverViewModel(): ServerViewModel = notOpened()

        override fun libraryViewModel(): LibraryViewModel = notOpened()

        override fun switcherViewModel(handle: ChatEngine.ChatHandle): SwitcherViewModel = notOpened()

        override fun chatSamplingViewModel(chatId: Long, key: HfModel): ChatSamplingViewModel = notOpened()

        override fun chatViewModel(
            chatId: Long,
            startModel: HfModel?,
            styles: Flow<MessageStyle>?,
            saved: SavedStateHandle,
        ): ChatViewModel = notOpened()

        private fun notOpened(): Nothing = error("first run doesn't open this screen")
    }

    private companion object {
        const val WAIT_MILLIS = 10_000L
    }
}
