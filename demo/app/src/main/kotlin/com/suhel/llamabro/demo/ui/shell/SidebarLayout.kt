package com.suhel.llamabro.demo.ui.shell

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.isTraversalGroup
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.traversalIndex
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.suhel.llamabro.demo.R
import com.suhel.llamabro.demo.data.ChatSummary
import com.suhel.llamabro.demo.data.shownTitle
import com.suhel.llamabro.demo.designsystem.components.DemoIcons
import com.suhel.llamabro.demo.designsystem.components.DrawerFoot
import com.suhel.llamabro.demo.designsystem.components.DrawerFootEase
import com.suhel.llamabro.demo.designsystem.components.DrawerHead
import com.suhel.llamabro.demo.designsystem.components.NavRow
import com.suhel.llamabro.demo.designsystem.components.Notice
import com.suhel.llamabro.demo.designsystem.components.SearchField
import com.suhel.llamabro.demo.designsystem.foundation.DemoSpacing
import com.suhel.llamabro.demo.designsystem.foundation.LocalDemoColors
import com.suhel.llamabro.demo.designsystem.foundation.LocalGlass
import com.suhel.llamabro.demo.designsystem.layout.FloatingFrame
import com.suhel.llamabro.demo.designsystem.layout.drawerWidth
import com.suhel.llamabro.demo.designsystem.layout.topOnly
import com.suhel.llamabro.demo.designsystem.patterns.chat.ChatHistoryEntry
import com.suhel.llamabro.demo.designsystem.patterns.chat.ChatHistoryGroup
import com.suhel.llamabro.demo.designsystem.patterns.chat.ChatHistoryList
import com.suhel.llamabro.demo.text.resolve
import com.suhel.llamabro.demo.ui.models.DownloadsGlance
import java.time.ZoneId

/**
 * The Sidebar layout's drawer, stateful: it reads the groups, the search and the model count from [viewModel] and owns
 * the long-press sheet. Long-press a chat for Rename and Delete; [onDelete] deletes it.
 */
@Composable
fun SidebarDrawer(
    viewModel: ShellViewModel,
    currentChatId: Long?,
    onNewChat: () -> Unit,
    onOpenChat: (Long) -> Unit,
    onModels: () -> Unit,
    onDownloads: () -> Unit,
    onLibrary: () -> Unit,
    onServer: () -> Unit,
    onSettings: () -> Unit,
    onDelete: (Long) -> Unit,
) {
    val groups by viewModel.groups.collectAsStateWithLifecycle()
    val searchText by viewModel.searchText.collectAsStateWithLifecycle()
    val modelCount by viewModel.modelCount.collectAsStateWithLifecycle()
    val serving by viewModel.serving.collectAsStateWithLifecycle()
    // the rows' times are read against the moment the groups were made, so a row and its group agree
    val now = remember(groups) { viewModel.now() }
    val downloads by viewModel.downloadsGlance.collectAsStateWithLifecycle()
    var pressed by remember { mutableStateOf<ChatSummary?>(null) }
    DrawerContent(
        groups,
        searchText,
        modelCount,
        currentChatId,
        now,
        viewModel.zone(),
        onSearch = viewModel::search,
        onNewChat = onNewChat,
        onOpenChat = onOpenChat,
        onModels = onModels,
        onDownloads = onDownloads,
        downloads = downloads,
        onLibrary = onLibrary,
        onServer = onServer,
        onSettings = onSettings,
        onLongPress = { pressed = it },
        serving = serving,
    )
    pressed?.let {
        ChatActionsSheet(it.id, shownTitle(it.title).resolve(), { pressed = null }, viewModel::rename, onDelete)
    }
}

/**
 * The drawer, stateless (demo design §4.2, D126 "Quiet list"): the app's name with New chat, the search, the chats in
 * Today / This week / Earlier groups with each one's time, then Models, Library, Server and Settings as labelled rows
 * at the foot. [currentChatId] marks the open chat; [now] and [zone] give the rows their times.
 */
@Composable
fun DrawerContent(
    groups: List<ChatGroup>,
    searchText: String,
    modelCount: ModelCount?,
    currentChatId: Long?,
    now: Long,
    zone: ZoneId,
    onSearch: (String) -> Unit,
    onNewChat: () -> Unit,
    onOpenChat: (Long) -> Unit,
    onModels: () -> Unit,
    onDownloads: () -> Unit,
    onLibrary: () -> Unit,
    onServer: () -> Unit,
    onSettings: () -> Unit,
    onLongPress: (ChatSummary) -> Unit,
    modifier: Modifier = Modifier,
    /** Whether the phone is serving a model to the Wi-Fi: the Server row says so. */
    serving: Boolean = false,
    /** The downloads at a glance, for their row; null until they are read. */
    downloads: DownloadsGlance? = null,
) {
    FloatingFrame(
        top = {
            Column {
                DrawerHead(
                    stringResource(R.string.app_name),
                    DemoIcons.NewChat,
                    stringResource(R.string.common_new_chat),
                    onNewChat,
                    Modifier.semantics { traversalIndex = -1f },
                )
                SearchField(
                    searchText,
                    onSearch,
                    stringResource(R.string.common_search_chats),
                    Modifier
                        .fillMaxWidth()
                        .padding(horizontal = DemoSpacing.gutter)
                        .padding(top = DemoSpacing.compact, bottom = DemoSpacing.inline),
                )
            }
        },
        bottom = {
            DrawerFoot(Modifier.semantics { traversalIndex = -1f }) {
                // before the library is read the count is unknown: "Models" alone, not a "0" that a frame later
                // corrects
                NavRow(
                    DemoIcons.Models,
                    stringResource(R.string.common_models),
                    onModels,
                    note = modelCount?.note?.resolve(),
                )
                NavRow(
                    DemoIcons.Download,
                    stringResource(R.string.common_downloads),
                    onDownloads,
                    note = downloads?.note?.resolve(),
                )
                NavRow(DemoIcons.Library, stringResource(R.string.common_library), onLibrary)
                NavRow(
                    DemoIcons.Serve,
                    stringResource(R.string.common_server),
                    onServer,
                    note = if (serving) stringResource(R.string.shell_running) else null,
                )
                NavRow(DemoIcons.Settings, stringResource(R.string.common_settings), onSettings)
            }
        },
        // the drawer's page is drawn on its panel, which the bars blur with it
        pageColor = LocalDemoColors.current.panel,
        // the places stay at the drawer's foot, under a keyboard the search raises, not pushed up over the chats
        bottomOverKeyboard = false,
        // the blur is whole from the divider down, as the header's is above its search (D245)
        bottomEase = DrawerFootEase + LocalGlass.current.bar.fade,
        modifier =
            modifier
                .fillMaxSize()
                .drawerWidth()
                .testTag("drawer")
                // a screen reader reaches the head and the foot first, not after every chat
                .semantics { isTraversalGroup = true },
    ) { bars ->
        if (groups.isEmpty()) {
            // a plain line at the top of where the chats would be, never centred in empty space (D117), on the rows'
            // 24 dp text line
            Notice(
                stringResource(
                    if (searchText.isBlank()) R.string.common_no_chats_yet else R.string.common_no_chats_match,
                ),
                Modifier.padding(bars.topOnly()).padding(start = DemoSpacing.block),
            )
        } else {
            ChatHistoryList(
                groups.map { group ->
                    ChatHistoryGroup(
                        stringResource(group.group.label),
                        group.chats.map {
                            ChatHistoryEntry(
                                it.id,
                                shownTitle(it.title).resolve(),
                                it.id == currentChatId,
                                ChatListFormat.rowTime(it.updatedAt, now, zone),
                            )
                        },
                    )
                },
                onClick = onOpenChat,
                onLongClick = { id ->
                    groups.firstNotNullOfOrNull { g -> g.chats.firstOrNull { it.id == id } }?.let(onLongPress)
                },
                modifier = Modifier.fillMaxSize().testTag("chat_list"),
                bars = bars,
            )
        }
    }
}
