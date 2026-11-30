package com.suhel.llamabro.demo.ui.shell

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavBackStackEntry
import androidx.navigation.NavController
import com.suhel.llamabro.demo.data.AppLayout

/** Where an entry keeps the chat it shows, which a new chat's route doesn't say: its first message makes the chat. */
private const val SHOWN_CHAT = "shown_chat"

private val NavBackStackEntry.routeChat: Long get() = arguments?.getLong(Routes.CHAT_ARG) ?: Routes.NEW_CHAT_ID

/** Records the chat the entry shows, once it is made. */
internal fun NavBackStackEntry.showsChat(id: Long) {
    savedStateHandle[SHOWN_CHAT] = id
}

/**
 * The chat the entry shows, [Routes.NEW_CHAT_ID] until a new one is made; null for a page that isn't a chat. State,
 * because a new chat's first message changes it while it is on screen.
 */
@Composable
internal fun NavBackStackEntry.currentChat(): Long? {
    if (destination.route != Routes.CHAT_PATTERN) return null
    val shown by remember(this) { savedStateHandle.getStateFlow(SHOWN_CHAT, routeChat) }.collectAsStateWithLifecycle()
    return shown
}

/**
 * Opens a tab's page over the list alone, so the tabs switch between their pages and never stack them. The list is
 * then only ever the first page: no chat lies under it, and one deleted from it is in no history.
 */
internal fun NavController.openTab(route: String) {
    openList()
    if (route != Routes.CHATS) navigate(route)
}

/**
 * Puts a new chat in place of the one on screen, which is deleted: its screen would go on writing to a chat that is
 * gone. A chat opened under Sidebar has nothing beneath it; in Chat list, the list goes there.
 */
internal fun NavController.replaceOpenChat(layout: AppLayout) {
    if (layout == AppLayout.ChatList && previousBackStackEntry == null) openList()
    navigate(Routes.chat(Routes.NEW_CHAT_ID)) { popUpTo(Routes.CHAT_PATTERN) { inclusive = true } }
}

/** Goes back to the list, or makes it the only page when it isn't in the history. */
internal fun NavController.openList() {
    // the list already on screen stays as it is: popping to it pops nothing, which reads as if it weren't there
    if (currentDestination?.route == Routes.CHATS) return
    if (!popBackStack(Routes.CHATS, inclusive = false)) {
        navigate(Routes.CHATS) { popUpTo(graph.id) { inclusive = true } }
    }
}
