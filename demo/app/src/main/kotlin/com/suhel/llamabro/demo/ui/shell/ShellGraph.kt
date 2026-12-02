package com.suhel.llamabro.demo.ui.shell

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavBackStackEntry
import androidx.navigation.NavGraphBuilder
import androidx.navigation.NavHostController
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.navArgument
import com.suhel.llamabro.demo.data.AppLayout
import com.suhel.llamabro.demo.designsystem.effects.screenEnter
import com.suhel.llamabro.demo.designsystem.effects.screenExit
import com.suhel.llamabro.demo.designsystem.foundation.animationsDisabled
import com.suhel.llamabro.demo.ui.Screens
import com.suhel.llamabro.demo.ui.library.LibraryScreen
import com.suhel.llamabro.demo.ui.models.DownloadsNav
import com.suhel.llamabro.demo.ui.models.DownloadsRoute
import com.suhel.llamabro.demo.ui.models.ModelsRoute
import com.suhel.llamabro.demo.ui.server.DockedScreen
import com.suhel.llamabro.demo.ui.server.ServerScreen
import com.suhel.llamabro.demo.ui.settings.AboutScreen
import com.suhel.llamabro.demo.ui.settings.AppearanceScreen
import com.suhel.llamabro.demo.ui.settings.DefaultModelScreen
import com.suhel.llamabro.demo.ui.settings.GlassScreen
import com.suhel.llamabro.demo.ui.settings.InferenceModelScreen
import com.suhel.llamabro.demo.ui.settings.InferenceScreen
import com.suhel.llamabro.demo.ui.settings.InstructionsScreen
import com.suhel.llamabro.demo.ui.settings.MemoryScreen
import com.suhel.llamabro.demo.ui.settings.ProcessorScreen
import com.suhel.llamabro.demo.ui.settings.SettingsHomeScreen
import com.suhel.llamabro.demo.ui.settings.SettingsViewModel
import com.suhel.llamabro.demo.ui.settings.TokenScreen
import com.suhel.llamabro.demo.ui.settings.VoiceScreen
import com.suhel.llamabro.hub.HfModel

/**
 * The moves every page of the graph shares in [layout]: Back, Models, a new chat on a model, a chat by its id, and the
 * drawer (Sidebar's; a no-op in Chat list).
 */
internal data class ShellNav(
    val nav: NavHostController,
    val layout: AppLayout,
    val deleteChat: (Long) -> Unit,
    val openDrawer: () -> Unit,
) {
    fun go(route: String) = nav.navigate(route) { launchSingleTop = true }

    fun openChat(id: Long) =
        nav.navigate(Routes.chat(id)) {
            if (layout == AppLayout.Sidebar) popUpTo(Routes.CHAT_PATTERN) { inclusive = true }
        }

    fun back() {
        if (layout == AppLayout.ChatList && nav.previousBackStackEntry == null) {
            // a chat opened under Sidebar has nothing beneath it; in Chat list, Back from it is the list
            nav.openList()
        } else {
            nav.popBackStack()
        }
    }

    fun models(query: String = "") = nav.navigate(Routes.models(query)) { launchSingleTop = true }

    /** A card's "Chat with": a new chat on its model, in place of the chat the Sidebar shows, as New chat does. */
    fun chatWith(key: HfModel) =
        nav.navigate(Routes.newChatWith(key)) {
            if (layout == AppLayout.Sidebar) popUpTo(Routes.CHAT_PATTERN) { inclusive = true }
        }
}

@Composable
internal fun Graph(
    screens: Screens,
    moves: ShellNav,
    start: String,
    shell: ShellViewModel,
    settings: SettingsViewModel,
    chatScreen: @Composable (Long, ChatChrome) -> Unit,
) {
    // screens fade through, never crossfade: the chat's greeting, orb and chips drew over the Models rows for 300 ms.
    // The one leaving fades out, then the one arriving fades in, on the text motion tokens, both along one axis (D160):
    // forward from the end, back from the start
    val still = animationsDisabled()
    NavHost(
        moves.nav,
        startDestination = start,
        enterTransition = { screenEnter(still) },
        exitTransition = { screenExit(still) },
        popEnterTransition = { screenEnter(still, back = true) },
        popExitTransition = { screenExit(still, back = true) },
    ) {
        chatPages(moves, shell, chatScreen)
        modelPages(screens, moves, shell)
        serverAndLibraryPages(screens, moves)
        settingsPages(moves, settings)
    }
}

private fun NavGraphBuilder.chatPages(
    moves: ShellNav,
    shell: ShellViewModel,
    chatScreen: @Composable (Long, ChatChrome) -> Unit,
) {
    composable(Routes.CHATS) { entry: NavBackStackEntry ->
        // a second tap while the list slides away would open the chat again over the first: the list opens only
        // while it is the page on top
        fun open(id: Long) {
            if (entry.lifecycle.currentState == Lifecycle.State.RESUMED) moves.openChat(id)
        }
        ChatListHome(
            shell,
            ::open,
            onNewChat = { open(Routes.NEW_CHAT_ID) },
            onDelete = moves.deleteChat,
        )
    }
    composable(
        Routes.CHAT_PATTERN,
        arguments =
            listOf(
                navArgument(Routes.CHAT_ARG) { type = NavType.LongType },
                navArgument(Routes.CHAT_MODEL_ARG) {
                    type = NavType.StringType
                    nullable = true
                    defaultValue = null
                },
            ),
    ) { entry: NavBackStackEntry ->
        val id = entry.arguments?.getLong(Routes.CHAT_ARG) ?: 0L
        val startModel =
            entry.arguments
                ?.getString(Routes.CHAT_MODEL_ARG)
                ?.let { runCatching { HfModel.parse(it) }.getOrNull() }
        chatScreen(
            id,
            ChatChrome(
                moves.layout,
                moves.openDrawer,
                moves::back,
                { moves.openChat(Routes.NEW_CHAT_ID) },
                { moves.models() },
                { moves.go(Routes.TOKEN) },
                onProcessor = { moves.go(Routes.PROCESSOR) },
                onChatResolved = entry::showsChat,
                startModel = startModel,
                onRename = shell::rename,
                onDelete = moves.deleteChat,
            ),
        )
    }
}

private fun NavGraphBuilder.modelPages(screens: Screens, moves: ShellNav, shell: ShellViewModel) {
    composable(
        Routes.MODELS,
        arguments =
            listOf(
                navArgument(Routes.QUERY_ARG) {
                    type = NavType.StringType
                    defaultValue = ""
                },
            ),
    ) { entry ->
        val seenFirstRun by shell.seenFirstRun.collectAsStateWithLifecycle()
        // Back only when something is under the page: a fresh install starts here (models-page design §2)
        val under = remember(entry) { moves.nav.previousBackStackEntry != null }
        ModelsRoute(
            screens,
            entry.arguments?.getString(Routes.QUERY_ARG).orEmpty(),
            onBack = if (under) moves::back else null,
            onChatWith = moves::chatWith,
            // the first Get on a fresh install opens a new chat on its model in the page's place
            onFirstGet = { key ->
                moves.nav.navigate(Routes.newChatWith(key)) { popUpTo(Routes.MODELS) { inclusive = true } }
            },
            // Chat list has a Settings tab; Sidebar's drawer opens from a chat alone, so first run's page offers it
            onSettings = if (!under && moves.layout == AppLayout.Sidebar) ({ moves.go(Routes.SETTINGS) }) else null,
            onDownloads = { moves.go(Routes.DOWNLOADS) },
            initialIntro = seenFirstRun?.not(),
        )
    }
    composable(Routes.DOWNLOADS) {
        DownloadsRoute(screens, DownloadsNav(moves::back, { moves.models() }, moves::chatWith))
    }
}

private fun NavGraphBuilder.serverAndLibraryPages(screens: Screens, moves: ShellNav) {
    composable(Routes.SERVER) { entry ->
        // Back only when something is under the page: in Chat list it is a tab of its own
        val under = remember(entry) { moves.nav.previousBackStackEntry != null }
        ServerScreen(
            screens,
            onBack = if (under) moves::back else null,
            onGetModels = { moves.models() },
            onDock = { moves.go(Routes.SERVER_DOCKED) },
        )
    }
    composable(Routes.SERVER_DOCKED) { DockedScreen(screens, moves::back) }
    composable(Routes.LIBRARY) { entry ->
        // Back only when something is under the page: in Chat list it is a tab of its own
        val under = remember(entry) { moves.nav.previousBackStackEntry != null }
        LibraryScreen(screens, onBack = if (under) moves::back else null)
    }
}

private fun NavGraphBuilder.settingsPages(moves: ShellNav, settings: SettingsViewModel) {
    val back = moves::back
    composable(Routes.SETTINGS) { SettingsHomeScreen(settings, back, onOpen = moves::go, routes = settingsRoutes) }
    composable(Routes.APPEARANCE) { AppearanceScreen(settings, back) { moves.nav.navigate(Routes.GLASS) } }
    composable(Routes.INSTRUCTIONS) { InstructionsScreen(settings, back) }
    composable(Routes.DEFAULT_MODEL) { DefaultModelScreen(settings, back) }
    composable(Routes.TOKEN) { TokenScreen(settings, back) }
    composable(Routes.MEMORY) { MemoryScreen(settings, back) }
    composable(Routes.VOICE) { VoiceScreen(settings, back) }
    composable(Routes.PROCESSOR) { ProcessorScreen(settings, back) }
    composable(Routes.INFERENCE) {
        InferenceScreen(settings, back, onGetModels = { moves.models() }) { key ->
            moves.go(Routes.inferenceModel(key.toString()))
        }
    }
    composable(
        Routes.INFERENCE_MODEL,
        arguments = listOf(navArgument(Routes.INFERENCE_KEY_ARG) { type = NavType.StringType }),
    ) { entry ->
        val key =
            entry.arguments
                ?.getString(Routes.INFERENCE_KEY_ARG)
                ?.let { runCatching { HfModel.parse(it) }.getOrNull() }
        if (key != null) InferenceModelScreen(settings, key, back)
    }
    composable(Routes.ABOUT) { AboutScreen(back) }
    composable(Routes.GLASS) { GlassScreen(settings::setGlass, back) }
}
