package com.suhel.llamabro.demo.ui.shell

import android.annotation.SuppressLint
import android.os.Bundle
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavBackStackEntry
import androidx.navigation.NavController
import androidx.navigation.NavGraph
import androidx.navigation.navOptions

/** Where an entry keeps the chat it shows, which a new chat's route doesn't say: its first message makes the chat. */
private const val SHOWN_CHAT = "shown_chat"

/** The chat an entry shows, [Routes.NEW_CHAT_ID] until a new one is made; null for a page that isn't a chat. */
private val NavBackStackEntry.chat: Long?
    get() = if (destination.route == Routes.CHAT_PATTERN) savedStateHandle[SHOWN_CHAT] ?: routeChat else null

private val NavBackStackEntry.routeChat: Long get() = arguments?.getLong(Routes.CHAT_ARG) ?: Routes.NEW_CHAT_ID

/** Records the chat the entry shows, once it is made. */
internal fun NavBackStackEntry.showsChat(id: Long) {
    savedStateHandle[SHOWN_CHAT] = id
}

/** [chat] as state: a new chat's first message changes it while it is on screen. */
@Composable
internal fun NavBackStackEntry.currentChat(): Long? {
    if (destination.route != Routes.CHAT_PATTERN) return null
    val shown by remember(this) { savedStateHandle.getStateFlow(SHOWN_CHAT, routeChat) }.collectAsStateWithLifecycle()
    return shown
}

/**
 * Takes every screen of chat [id] out of the history, wherever it lies, so Back never reaches a deleted chat. A page
 * left over the same page goes too, or Back from it would seem to do nothing. The rest stays in its order. The
 * navigation library removes screens only from the top, so those above a removed one are popped and opened again, the
 * last of each kind with its state: the page on screen is never drawn anew.
 */
@SuppressLint("RestrictedApi") // the library has no public way to read what lies under the top two screens
internal fun NavController.forgetChat(id: Long) {
    val screens = currentBackStack.value.filterNot { it.destination is NavGraph }
    val others = screens.filterNot { it.chat == id }
    val kept =
        others.filterIndexed { i, screen ->
            screen.chat != null || screen.destination != others.getOrNull(i + 1)?.destination
        }
    val untouched = screens.zip(kept).takeWhile { (before, after) -> before === after }.size
    val reopened = kept.drop(untouched).map { it to it.argumentsToReopen() }
    // the library keeps one saved state for each destination
    val withState = reopened.map { (screen, _) -> screen }.asReversed().distinctBy { it.destination.id }
    for (screen in screens.drop(untouched).asReversed()) {
        popBackStack(screen.destination.id, inclusive = true, saveState = screen in withState)
    }
    for ((screen, arguments) in reopened) {
        navigate(screen.destination.id, arguments, navOptions { restoreState = screen in withState })
    }
}

/** The entry's arguments, with the chat it shows now; read before the entry is closed. */
private fun NavBackStackEntry.argumentsToReopen(): Bundle? {
    val shown = chat
    return arguments?.let(::Bundle)?.apply { if (shown != null) putLong(Routes.CHAT_ARG, shown) }
}
