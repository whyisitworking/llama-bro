package com.suhel.llamabro.demo.ui.shell

import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalActivity
import androidx.compose.animation.Crossfade
import androidx.compose.foundation.isSystemInDarkTheme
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
import androidx.navigation.NavHostController
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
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
import com.suhel.llamabro.demo.designsystem.foundation.DarkDemoColors
import com.suhel.llamabro.demo.designsystem.foundation.DemoTheme
import com.suhel.llamabro.demo.designsystem.foundation.LightDemoColors
import com.suhel.llamabro.demo.designsystem.foundation.LocalGlass
import com.suhel.llamabro.demo.designsystem.foundation.LocalGlassTier
import com.suhel.llamabro.demo.designsystem.foundation.ThemeMode
import com.suhel.llamabro.demo.designsystem.layout.AppCanvas
import com.suhel.llamabro.demo.designsystem.layout.FloatingFrame
import com.suhel.llamabro.demo.designsystem.layout.LocalBottomOverlay
import com.suhel.llamabro.demo.designsystem.patterns.chat.LocalCodeMarker
import com.suhel.llamabro.demo.ui.Screens
import com.suhel.llamabro.demo.ui.chat.CodeMarks
import com.suhel.llamabro.demo.ui.settings.SettingsRoutes
import com.suhel.llamabro.demo.ui.settings.SettingsViewModel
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
    /** The server runs: the menu that leads to it has a dot (D247). */
    val serving: Boolean = false,
)

/** What a screen reader says of the dot on the way to the server while it runs (D247). */
internal const val SERVER_RUNNING = "Server running"

internal val settingsRoutes =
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
                AppCanvas(
                    Modifier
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
        // remembered: the graph's builder captures it, and a new one would make the NavHost build its graph again
        val moves =
            remember(nav, current, shell, currentChat) {
                ShellNav(
                    nav,
                    current,
                    deleteChat = { id ->
                        shell.delete(id)
                        if (id == currentChat) nav.replaceOpenChat(current)
                    },
                    openDrawer = { drawerOpen = true },
                )
            }
        when (current) {
            AppLayout.Sidebar -> {
                SidebarShell(shell, moves, currentChat, route, drawerOpen, { drawerOpen = it }) {
                    Graph(screens, moves, start, shell, settings, chatScreen)
                }
            }

            AppLayout.ChatList -> {
                // Chat list has no drawer
                val noDrawer = remember(moves) { moves.copy(openDrawer = {}) }
                val serving by shell.serving.collectAsStateWithLifecycle()
                ChatListShell(nav, route, serving) { Graph(screens, noDrawer, start, shell, settings, chatScreen) }
            }
        }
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
                        IconAction(
                            DemoIcons.Menu,
                            "Chats",
                            onClick = chrome.onMenu,
                            mark = SERVER_RUNNING.takeIf { chrome.serving },
                        )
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
            ThemeMode.System -> isSystemInDarkTheme()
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

/** Sidebar: the pages under the drawer, which the chat's swipe or its menu button opens. */
@Composable
internal fun SidebarShell(
    shell: ShellViewModel,
    moves: ShellNav,
    currentChat: Long?,
    route: String?,
    drawerOpen: Boolean,
    onDrawerOpen: (Boolean) -> Unit,
    pages: @Composable () -> Unit,
) {
    // Back closes an open drawer before it leaves the screen
    BackHandler(enabled = drawerOpen) { onDrawerOpen(false) }

    // every link closes the drawer, then goes
    fun closing(go: () -> Unit) {
        onDrawerOpen(false)
        go()
    }
    DemoDrawer(
        open = drawerOpen,
        onOpenChange = onDrawerOpen,
        // the swipe is the chat's; on other pages a sideways drag belongs to their content, and Back leaves them
        gesturesEnabled = route == Routes.CHAT_PATTERN,
        drawerContent = {
            SidebarDrawer(
                shell,
                currentChat,
                onNewChat = { closing { moves.openChat(Routes.NEW_CHAT_ID) } },
                onOpenChat = { closing { moves.openChat(it) } },
                onModels = { closing { moves.go(Routes.models()) } },
                onDownloads = { closing { moves.go(Routes.DOWNLOADS) } },
                onLibrary = { closing { moves.go(Routes.LIBRARY) } },
                onServer = { closing { moves.go(Routes.SERVER) } },
                onSettings = { closing { moves.go(Routes.SETTINGS) } },
                onDelete = moves.deleteChat,
            )
        },
        content = pages,
    )
}

/** Chat list: the pages under the tabs, which float over their bottom (D148) on the tabs' routes. */
@Composable
internal fun ChatListShell(
    nav: NavHostController,
    route: String?,
    serving: Boolean,
    pages: @Composable () -> Unit,
) {
    val tab =
        when (route) {
            Routes.CHATS -> 0
            Routes.MODELS -> 1
            Routes.LIBRARY -> 2
            Routes.SERVER -> 3
            Routes.SETTINGS -> 4
            else -> null
        }
    // the page scrolls on under the tabs, its end kept clear
    var tabsHeight by remember { mutableStateOf(0.dp) }
    val density = LocalDensity.current
    // the screens are the tabs' page: blurred under their layer and bent through their glass
    val screensPage = rememberBackdrop()
    Box(Modifier.fillMaxSize()) {
        CompositionLocalProvider(LocalBottomOverlay provides if (tab != null) tabsHeight else 0.dp) {
            Box(Modifier.fillMaxSize().backdropSource(screensPage)) { pages() }
        }
        if (tab != null) {
            BottomTabs(
                // the Server tab has a dot while the server runs (D247)
                ChatListTabs.map { if (serving && it == ServerTab) it.copy(mark = SERVER_RUNNING) else it },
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
