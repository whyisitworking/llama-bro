package com.suhel.llamabro.demo.ui.shell

import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalActivity
import androidx.compose.animation.Crossfade
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTagsAsResourceId
import androidx.compose.ui.unit.dp
import androidx.core.graphics.drawable.toDrawable
import androidx.core.view.WindowCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.createSavedStateHandle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavBackStackEntry
import androidx.navigation.NavHostController
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.suhel.llamabro.demo.data.AppLayout
import com.suhel.llamabro.demo.designsystem.components.BackAction
import com.suhel.llamabro.demo.designsystem.components.BottomTabs
import com.suhel.llamabro.demo.designsystem.components.DemoDrawer
import com.suhel.llamabro.demo.designsystem.components.DemoIcons
import com.suhel.llamabro.demo.designsystem.components.EmptyLine
import com.suhel.llamabro.demo.designsystem.components.IconAction
import com.suhel.llamabro.demo.designsystem.components.TopBar
import com.suhel.llamabro.demo.designsystem.effects.glass.WindowGlass
import com.suhel.llamabro.demo.designsystem.effects.glass.backdropSource
import com.suhel.llamabro.demo.designsystem.effects.glass.rememberBackdrop
import com.suhel.llamabro.demo.designsystem.effects.screenEnter
import com.suhel.llamabro.demo.designsystem.effects.screenExit
import com.suhel.llamabro.demo.designsystem.foundation.DarkDemoColors
import com.suhel.llamabro.demo.designsystem.foundation.DemoTheme
import com.suhel.llamabro.demo.designsystem.foundation.LightDemoColors
import com.suhel.llamabro.demo.designsystem.foundation.LocalDemoColors
import com.suhel.llamabro.demo.designsystem.foundation.LocalGlass
import com.suhel.llamabro.demo.designsystem.foundation.LocalGlassTier
import com.suhel.llamabro.demo.designsystem.foundation.ThemeMode
import com.suhel.llamabro.demo.designsystem.foundation.animationsDisabled
import com.suhel.llamabro.demo.designsystem.layout.FloatingFrame
import com.suhel.llamabro.demo.designsystem.layout.LocalBottomOverlay
import com.suhel.llamabro.demo.designsystem.patterns.chat.LocalCodeMarker
import com.suhel.llamabro.demo.ui.Screens
import com.suhel.llamabro.demo.ui.chat.CodeMarks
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
import com.suhel.llamabro.demo.ui.settings.SettingsRoutes
import com.suhel.llamabro.demo.ui.settings.SettingsViewModel
import com.suhel.llamabro.demo.ui.settings.TokenScreen
import com.suhel.llamabro.demo.ui.settings.VoiceScreen
import com.suhel.llamabro.hub.HfModel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.first

/**
 * What a chat screen needs from the shell around it: which layout it is in and how to open the drawer, go back, start a
 * chat.
 */
class ChatChrome(
    val layout: AppLayout,
    val onMenu: () -> Unit,
    val onBack: () -> Unit,
    val onNewChat: () -> Unit,
    val onGetModels: () -> Unit = {},
    val onToken: () -> Unit = {},
    /** Settings › Processor, where the chip is chosen (D72, D157). */
    val onProcessor: () -> Unit = {},
    /** The id of the chat on screen once it has one: a new chat is made with its first message. */
    val onChatResolved: (Long) -> Unit = {},
    /** The model a new chat starts on, chosen on a model's card ("Chat with"); null for the usual one. */
    val startModel: HfModel? = null,
    /** Renames a chat, as its list does. */
    val onRename: (Long, String) -> Unit = { _, _ -> },
    /** Deletes the chat on screen, and shows a new one in its place. */
    val onDelete: (Long) -> Unit = {},
)

private val settingsRoutes =
    SettingsRoutes(
        appearance = Routes.APPEARANCE,
        instructions = Routes.INSTRUCTIONS,
        defaultModel = Routes.DEFAULT_MODEL,
        token = Routes.TOKEN,
        inference = Routes.INFERENCE,
        processor = Routes.PROCESSOR,
        memory = Routes.MEMORY,
        voice = Routes.VOICE,
        about = Routes.ABOUT,
    )

/**
 * The whole app: the theme, then one of the two layouts (demo design §4.2) around one navigation graph. Switching
 * layout crossfades and keeps the open chat open. [chatScreen] is the chat screen.
 */
@Composable
fun AppShell(
    screens: Screens,
    chatScreen: @Composable (chatId: Long, chrome: ChatChrome) -> Unit = { _, chrome -> EmptyChatScreen(chrome) },
    /** Called once the layout and the start screen are known (the settings and the cache scan): the splash ends. */
    onReady: () -> Unit = {},
    /** Each asks for Downloads: a download notification was tapped. */
    openDownloads: Flow<Unit> = emptyFlow(),
) {
    val shell = viewModel { screens.shellViewModel(createSavedStateHandle()) }
    val settings = viewModel { screens.settingsViewModel() }
    val theme by shell.theme.collectAsStateWithLifecycle()
    val layout by shell.layout.collectAsStateWithLifecycle()
    val firstRun by shell.startsWithFirstRun.collectAsStateWithLifecycle()
    val seen by shell.seenFirstRun.collectAsStateWithLifecycle()
    SystemBars(theme)
    // the glass as the person tuned it on Settings › Appearance › Glass (D152); null until it is read; and as much of
    // it as this phone can afford (D153)
    val glass by shell.glass.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val tier = remember(context) { glassTierOf(context) }
    DemoTheme(theme) {
        CompositionLocalProvider(
            LocalGlass provides (glass ?: LocalGlass.current),
            LocalGlassTier provides tier,
            LocalCodeMarker provides CodeMarks,
        ) {
            // the whole window is the page under the bottom sheets' glass (D176), which open in windows of their own
            WindowGlass {
                Box(
                    Modifier
                        .fillMaxSize()
                        .background(LocalDemoColors.current.canvas)
                        // the benchmarks (UI Automator) find the screens by their tags
                        .semantics { testTagsAsResourceId = true }
                        .testTag("shell_root"),
                ) {
                    // the start destination is decided once, when both the layout and first run are known
                    val start = firstRun
                    val shown = layout
                    // first run's seen flag too: the Models page's intro is drawn from it on the first frame; and the
                    // glass, so a tuned glass never flickers in after a frame of the default
                    val read = seen != null && glass != null
                    if (shown != null && start != null && read) {
                        Shell(screens, shown, start, shell, settings, chatScreen, openDownloads)
                        SideEffect(onReady)
                    }
                }
            }
        }
    }
}

@Composable
private fun Shell(
    screens: Screens,
    layout: AppLayout,
    startsWithFirstRun: Boolean,
    shell: ShellViewModel,
    settings: SettingsViewModel,
    chatScreen: @Composable (Long, ChatChrome) -> Unit,
    openDownloads: Flow<Unit>,
) {
    val nav = rememberNavController()
    val start = remember { Routes.start(startsWithFirstRun, layout) }
    val entry by nav.currentBackStackEntryAsState()
    val route = entry?.destination?.route
    var drawerOpen by rememberSaveable { mutableStateOf(false) }
    val currentChat = entry?.currentChat()

    // the chat list home only exists in the Chat list layout: switching to Sidebar from it opens a new chat
    LaunchedEffect(layout, route) {
        if (layout == AppLayout.Sidebar && route == Routes.CHATS) {
            nav.navigate(Routes.chat(Routes.NEW_CHAT_ID)) { popUpTo(Routes.CHATS) { inclusive = true } }
        }
    }

    LaunchedEffect(nav, openDownloads) {
        // the graph is set once the host below composes: a tap that started the app waits for it
        nav.currentBackStackEntryFlow.first()
        openDownloads.collect {
            drawerOpen = false
            nav.navigate(Routes.DOWNLOADS) { launchSingleTop = true }
        }
    }

    Crossfade(layout, label = "layout", modifier = Modifier.testTag("layout_switch")) { current ->
        val go = { to: String -> nav.navigate(to) { launchSingleTop = true } }
        val openChat = { id: Long ->
            nav.navigate(Routes.chat(id)) {
                if (current == AppLayout.Sidebar) popUpTo(Routes.CHAT_PATTERN) { inclusive = true }
            }
        }
        val deleteChat = { id: Long ->
            shell.delete(id)
            if (id == currentChat) nav.replaceOpenChat(current)
        }
        when (current) {
            AppLayout.Sidebar -> {
                // Back closes an open drawer before it leaves the screen
                BackHandler(enabled = drawerOpen) { drawerOpen = false }
                DemoDrawer(
                    open = drawerOpen,
                    onOpenChange = { drawerOpen = it },
                    // the swipe is the chat's; on other pages a sideways drag belongs to their content, and Back
                    // leaves them
                    gesturesEnabled = route == Routes.CHAT_PATTERN,
                    drawerContent = {
                        SidebarDrawer(
                            shell,
                            currentChat,
                            onNewChat = {
                                drawerOpen = false
                                openChat(Routes.NEW_CHAT_ID)
                            },
                            onOpenChat = {
                                drawerOpen = false
                                openChat(it)
                            },
                            onModels = {
                                drawerOpen = false
                                go(Routes.models())
                            },
                            onDownloads = {
                                drawerOpen = false
                                go(Routes.DOWNLOADS)
                            },
                            onLibrary = {
                                drawerOpen = false
                                go(Routes.LIBRARY)
                            },
                            onServer = {
                                drawerOpen = false
                                go(Routes.SERVER)
                            },
                            onSettings = {
                                drawerOpen = false
                                go(Routes.SETTINGS)
                            },
                            onDelete = deleteChat,
                        )
                    },
                ) {
                    Graph(
                        screens,
                        nav,
                        start,
                        current,
                        shell,
                        settings,
                        chatScreen,
                        openChat,
                        deleteChat,
                        { drawerOpen = true },
                    )
                }
            }

            AppLayout.ChatList -> {
                val tab =
                    when (route) {
                        Routes.CHATS -> 0
                        Routes.MODELS -> 1
                        Routes.LIBRARY -> 2
                        Routes.SERVER -> 3
                        Routes.SETTINGS -> 4
                        else -> null
                    }
                // the tabs float over the page's bottom (D148): the page scrolls on under them, its end kept clear
                var tabsHeight by remember { mutableStateOf(0.dp) }
                val density = LocalDensity.current
                // the screens are the tabs' page: blurred under their layer and bent through their glass
                val screensPage = rememberBackdrop()
                Box(Modifier.fillMaxSize()) {
                    CompositionLocalProvider(LocalBottomOverlay provides if (tab != null) tabsHeight else 0.dp) {
                        Box(Modifier.fillMaxSize().backdropSource(screensPage)) {
                            Graph(
                                screens,
                                nav,
                                start,
                                current,
                                shell,
                                settings,
                                chatScreen,
                                openChat,
                                deleteChat,
                            ) {}
                        }
                    }
                    if (tab != null) {
                        BottomTabs(
                            ChatListTabs,
                            tab,
                            { if (it != tab) nav.openTab(chatListRoutes[it]) },
                            Modifier
                                .align(Alignment.BottomCenter)
                                .onSizeChanged { tabsHeight = with(density) { it.height.toDp() } },
                            backdrop = screensPage,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun Graph(
    screens: Screens,
    nav: NavHostController,
    start: String,
    layout: AppLayout,
    shell: ShellViewModel,
    settings: SettingsViewModel,
    chatScreen: @Composable (Long, ChatChrome) -> Unit,
    openChat: (Long) -> Unit,
    deleteChat: (Long) -> Unit,
    openDrawer: () -> Unit,
) {
    val back: () -> Unit = {
        if (layout == AppLayout.ChatList && nav.previousBackStackEntry == null) {
            // a chat opened under Sidebar has nothing beneath it; in Chat list, Back from it is the list
            nav.openList()
        } else {
            nav.popBackStack()
        }
    }
    val models = { query: String -> nav.navigate(Routes.models(query)) { launchSingleTop = true } }
    // a model card's "Chat with": a new chat on that model, in place of the chat the Sidebar shows, as New chat does
    val chatWith = { key: HfModel ->
        nav.navigate(Routes.newChatWith(key)) {
            if (layout == AppLayout.Sidebar) popUpTo(Routes.CHAT_PATTERN) { inclusive = true }
        }
    }
    // screens fade through, never crossfade: the chat's greeting, orb and chips drew over the Models rows for 300 ms.
    // The one leaving fades out, then the one arriving fades in, on the text motion tokens, both along one axis (D160):
    // forward from the end, back from the start
    val still = animationsDisabled()
    NavHost(
        nav,
        startDestination = start,
        enterTransition = { screenEnter(still) },
        exitTransition = { screenExit(still) },
        popEnterTransition = { screenEnter(still, back = true) },
        popExitTransition = { screenExit(still, back = true) },
    ) {
        composable(Routes.CHATS) {
            ChatListHome(shell, openChat, onNewChat = { openChat(Routes.NEW_CHAT_ID) }, onDelete = deleteChat)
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
                    layout,
                    openDrawer,
                    back,
                    { openChat(Routes.NEW_CHAT_ID) },
                    { models("") },
                    { nav.navigate(Routes.TOKEN) { launchSingleTop = true } },
                    onProcessor = { nav.navigate(Routes.PROCESSOR) { launchSingleTop = true } },
                    onChatResolved = entry::showsChat,
                    startModel = startModel,
                    onRename = shell::rename,
                    onDelete = deleteChat,
                ),
            )
        }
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
            val under = remember(entry) { nav.previousBackStackEntry != null }
            ModelsRoute(
                screens,
                entry.arguments?.getString(Routes.QUERY_ARG).orEmpty(),
                onBack = if (under) back else null,
                onChatWith = chatWith,
                // the first Get on a fresh install opens a new chat on its model in the page's place
                onFirstGet = { key ->
                    nav.navigate(Routes.newChatWith(key)) { popUpTo(Routes.MODELS) { inclusive = true } }
                },
                // Chat list has a Settings tab; Sidebar's drawer opens from a chat alone, so first run's page offers it
                onSettings =
                    if (!under && layout == AppLayout.Sidebar) {
                        { nav.navigate(Routes.SETTINGS) { launchSingleTop = true } }
                    } else {
                        null
                    },
                onDownloads = { nav.navigate(Routes.DOWNLOADS) { launchSingleTop = true } },
                initialIntro = seenFirstRun?.not(),
            )
        }
        composable(Routes.DOWNLOADS) {
            DownloadsRoute(screens, DownloadsNav(back, { models("") }, chatWith))
        }
        composable(Routes.SERVER) { entry ->
            // Back only when something is under the page: in Chat list it is a tab of its own
            val under = remember(entry) { nav.previousBackStackEntry != null }
            ServerScreen(
                screens,
                onBack = if (under) back else null,
                onGetModels = { models("") },
                onDock = { nav.navigate(Routes.SERVER_DOCKED) { launchSingleTop = true } },
            )
        }
        composable(Routes.SERVER_DOCKED) { DockedScreen(screens, back) }
        composable(Routes.LIBRARY) { entry ->
            // Back only when something is under the page: in Chat list it is a tab of its own
            val under = remember(entry) { nav.previousBackStackEntry != null }
            LibraryScreen(
                screens,
                onBack = if (under) back else null,
                onChangeDefault = { nav.navigate(Routes.DEFAULT_MODEL) { launchSingleTop = true } },
            )
        }
        composable(Routes.SETTINGS) {
            SettingsHomeScreen(settings, back, onOpen = { route ->
                nav.navigate(route) { launchSingleTop = true }
            }, routes = settingsRoutes)
        }
        composable(Routes.APPEARANCE) { AppearanceScreen(settings, back) { nav.navigate(Routes.GLASS) } }
        composable(Routes.INSTRUCTIONS) { InstructionsScreen(settings, back) }
        composable(Routes.DEFAULT_MODEL) { DefaultModelScreen(settings, back) }
        composable(Routes.TOKEN) { TokenScreen(settings, back) }
        composable(Routes.MEMORY) { MemoryScreen(settings, back) }
        composable(Routes.VOICE) { VoiceScreen(settings, back) }
        composable(Routes.PROCESSOR) { ProcessorScreen(settings, back) }
        composable(Routes.INFERENCE) {
            InferenceScreen(settings, back) { key ->
                nav.navigate(Routes.inferenceModel(key.toString())) { launchSingleTop = true }
            }
        }
        composable(
            Routes.INFERENCE_MODEL,
            arguments = listOf(navArgument(Routes.INFERENCE_KEY_ARG) { type = NavType.StringType }),
        ) { entry ->
            val key =
                entry.arguments
                    ?.getString(
                        Routes.INFERENCE_KEY_ARG,
                    )?.let { runCatching { HfModel.parse(it) }.getOrNull() }
            if (key != null) InferenceModelScreen(settings, key, back)
        }
        composable(Routes.ABOUT) { AboutScreen(back) }
        composable(Routes.GLASS) { GlassScreen(settings::setGlass, back) }
    }
}

/** A chat with no messages yet: the greeting the design gives. */
@Composable
private fun EmptyChatScreen(chrome: ChatChrome) {
    FloatingFrame(
        top = {
            TopBar(
                title = {},
                start = {
                    if (chrome.layout == AppLayout.Sidebar) {
                        IconAction(DemoIcons.Menu, "Chats", onClick = chrome.onMenu)
                    } else {
                        BackAction(chrome.onBack)
                    }
                },
            )
        },
        modifier = Modifier.fillMaxSize(),
    ) { bars ->
        Box(Modifier.fillMaxSize().padding(bars), contentAlignment = Alignment.Center) {
            EmptyLine("What's on your mind?")
        }
    }
}

/**
 * The status and navigation bar icons follow the app's own theme choice, not just the system's: a light-theme app on a
 * dark phone gets dark icons, so the clock stays readable. (`enableEdgeToEdge()` reads the system setting once;
 * calling it again from here leaked each activity's compose view, so only the icon appearance is set.)
 */
@Composable
private fun SystemBars(theme: ThemeMode) {
    val activity = LocalActivity.current ?: return
    val dark =
        when (theme) {
            ThemeMode.System -> androidx.compose.foundation.isSystemInDarkTheme()
            ThemeMode.Light -> false
            ThemeMode.Dark -> true
        }
    SideEffect {
        val controller =
            WindowCompat
                .getInsetsController(activity.window, activity.window.decorView)
        controller.isAppearanceLightStatusBars = !dark
        controller.isAppearanceLightNavigationBars = !dark
        // what shows behind the status bar and under a sheet's scrim is the window's own background, which follows the
        // phone's day or night setting: a dark app on a light phone would show a light strip, so it follows the app's
        // own choice
        activity.window.setBackgroundDrawable(
            (if (dark) DarkDemoColors.canvas else LightDemoColors.canvas).toArgb().toDrawable(),
        )
    }
}
