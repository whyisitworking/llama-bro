package com.suhel.llamabro.demo.ui.shell

import androidx.activity.compose.ReportDrawnWhen
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.suhel.llamabro.demo.R
import com.suhel.llamabro.demo.data.ChatSummary
import com.suhel.llamabro.demo.data.shownTitle
import com.suhel.llamabro.demo.designsystem.components.BottomTab
import com.suhel.llamabro.demo.designsystem.components.DemoFab
import com.suhel.llamabro.demo.designsystem.components.DemoIcons
import com.suhel.llamabro.demo.designsystem.components.Notice
import com.suhel.llamabro.demo.designsystem.components.SearchField
import com.suhel.llamabro.demo.designsystem.components.TopBar
import com.suhel.llamabro.demo.designsystem.components.TopBarTitle
import com.suhel.llamabro.demo.designsystem.layout.ListHomeScreen
import com.suhel.llamabro.demo.designsystem.patterns.chat.ChatRow
import com.suhel.llamabro.demo.text.resolve
import java.time.ZoneId

/** Where each of [ChatListTabs] goes, in their order. */
val chatListRoutes = listOf(Routes.CHATS, Routes.models(), Routes.LIBRARY, Routes.SERVER, Routes.SETTINGS)

/** A bottom tab of the Chat list layout: its name's string and its icon. */
data class ChatListTab(
    @param:StringRes val label: Int,
    val icon: ImageVector,
)

/** The Chat list layout's Server tab, which has a dot while the server runs (D247). */
val ServerTab = ChatListTab(R.string.common_server, DemoIcons.Serve)

/** The Chat list layout's bottom tabs. */
val ChatListTabs =
    listOf(
        ChatListTab(R.string.common_chats, DemoIcons.Chats),
        ChatListTab(R.string.common_models, DemoIcons.Models),
        ChatListTab(R.string.common_library, DemoIcons.Library),
        ServerTab,
        ChatListTab(R.string.common_settings, DemoIcons.Settings),
    )

/** The tabs in the phone's language; the Server tab has a dot while [serving] (D247). */
@Composable
fun chatListTabs(serving: Boolean): List<BottomTab> {
    val running = stringResource(R.string.common_server_running)
    return ChatListTabs.map { tab ->
        BottomTab(stringResource(tab.label), tab.icon, mark = running.takeIf { serving && tab == ServerTab })
    }
}

/**
 * The Chat list layout's home, stateful: the chats and the search text come from [viewModel], and the long-press
 * sheet is its own; [onDelete] deletes a chat. Typing in the search recomposes only the list.
 */
@Composable
fun ChatListHome(
    viewModel: ShellViewModel,
    onOpenChat: (Long) -> Unit,
    onNewChat: () -> Unit,
    onDelete: (Long) -> Unit,
) {
    val chats by viewModel.chats.collectAsStateWithLifecycle()
    val search by viewModel.searchText.collectAsStateWithLifecycle()
    var pressed by remember { mutableStateOf<ChatSummary?>(null) }
    // measured by the startup benchmark: "fully drawn" is the home with its chats on screen
    ReportDrawnWhen { chats.isNotEmpty() }
    val now = remember(chats) { viewModel.now() }
    val zone = remember { viewModel.zone() }
    ChatListContent(
        chats,
        search,
        now,
        zone,
        viewModel::search,
        onOpenChat,
        onNewChat,
        onLongPress = { pressed = it },
    )
    pressed?.let {
        ChatActionsSheet(it.id, shownTitle(it.title).resolve(), { pressed = null }, viewModel::rename, onDelete)
    }
}

/**
 * The Chat list layout's home, stateless (demo design §4.2): the "Chats" title, "Search chats", rows with the model's
 * initial, the title, the time and "<Model>: <last text>" or "You: <last text>", and a "New chat" button. No unread
 * counts, ticks or status.
 */
@Composable
fun ChatListContent(
    chats: List<ChatSummary>,
    search: String,
    now: Long,
    zone: ZoneId,
    onSearch: (String) -> Unit,
    onOpenChat: (Long) -> Unit,
    onNewChat: () -> Unit,
    onLongPress: (ChatSummary) -> Unit,
    modifier: Modifier = Modifier,
) {
    ListHomeScreen(
        topBar = { TopBar(title = { TopBarTitle(stringResource(R.string.common_chats)) }) },
        header = {
            SearchField(search, onSearch, stringResource(R.string.common_search_chats), Modifier.fillMaxWidth())
            if (chats.isEmpty()) {
                Notice(
                    stringResource(
                        if (search.isBlank()) R.string.common_no_chats_yet else R.string.common_no_chats_match,
                    ),
                )
            }
        },
        modifier = modifier,
        fab = { DemoFab(stringResource(R.string.common_new_chat), DemoIcons.NewChat, onNewChat) },
    ) { bars ->
        LazyColumn(Modifier.fillMaxSize().testTag("chat_list"), contentPadding = bars) {
            items(chats, key = { it.id }, contentType = { "chat" }) { chat ->
                ChatRow(
                    avatar = ChatListFormat.avatarLetter(chat.modelKey, stringResource(R.string.common_model)),
                    title = shownTitle(chat.title).resolve(),
                    time = ChatListFormat.rowTime(chat.updatedAt, now, zone),
                    preview = ChatListFormat.preview(chat).resolve(),
                    fromUser = chat.lastFromUser,
                    onClick = { onOpenChat(chat.id) },
                    onLongClick = { onLongPress(chat) },
                )
            }
        }
    }
}
