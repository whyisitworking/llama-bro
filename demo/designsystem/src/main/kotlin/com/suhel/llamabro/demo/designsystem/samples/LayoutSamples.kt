package com.suhel.llamabro.demo.designsystem.samples

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.suhel.llamabro.demo.designsystem.components.BackAction
import com.suhel.llamabro.demo.designsystem.components.BottomTab
import com.suhel.llamabro.demo.designsystem.components.BottomTabs
import com.suhel.llamabro.demo.designsystem.components.DemoDrawer
import com.suhel.llamabro.demo.designsystem.components.DemoIcons
import com.suhel.llamabro.demo.designsystem.components.DrawerFoot
import com.suhel.llamabro.demo.designsystem.components.DrawerHead
import com.suhel.llamabro.demo.designsystem.components.EmptyLine
import com.suhel.llamabro.demo.designsystem.components.IconAction
import com.suhel.llamabro.demo.designsystem.components.NavRow
import com.suhel.llamabro.demo.designsystem.components.SearchField
import com.suhel.llamabro.demo.designsystem.components.TopBar
import com.suhel.llamabro.demo.designsystem.components.TopBarTitle
import com.suhel.llamabro.demo.designsystem.foundation.DemoSpacing
import com.suhel.llamabro.demo.designsystem.foundation.DemoTheme
import com.suhel.llamabro.demo.designsystem.patterns.chat.ChatHistoryEntry
import com.suhel.llamabro.demo.designsystem.patterns.chat.ChatHistoryGroup
import com.suhel.llamabro.demo.designsystem.patterns.chat.ChatHistoryList
import com.suhel.llamabro.demo.designsystem.patterns.chat.InitialAvatar
import com.suhel.llamabro.demo.designsystem.patterns.settings.LayoutKind
import com.suhel.llamabro.demo.designsystem.patterns.settings.LayoutPreviewCard

internal val SampleTabs =
    listOf(
        BottomTab("Chats", DemoIcons.Chats),
        BottomTab("Models", DemoIcons.Models),
        BottomTab("Server", DemoIcons.Serve, mark = "Server running"),
        BottomTab("Settings", DemoIcons.Settings),
    )

/** The sidebar layout's top bar, a conversation's, the bottom tabs and the two layout previews of Appearance. */
@Composable
internal fun LayoutSamples() {
    SampleFrame {
        TopBar(
            title = { TopBarTitle("Gemma 3 4B", onClick = {}) },
            start = { IconAction(DemoIcons.Menu, "Chats", onClick = {}) },
            end = { IconAction(DemoIcons.NewChat, "New chat", onClick = {}) },
        )
        TopBar(
            title = {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(DemoSpacing.block),
                ) {
                    InitialAvatar("W", size = 32.dp)
                    TopBarTitle("Portfolio bio", subtitle = "Gemma 3 4B", onClick = {})
                }
            },
            start = { BackAction(onBack = {}) },
            divider = true,
        )
        BottomTabs(SampleTabs, selected = 0, onSelect = {})
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            LayoutPreviewCard(LayoutKind.Sidebar, "Sidebar", "A sidebar of chats", selected = false, onClick = {
            }, modifier = Modifier.weight(1f))
            LayoutPreviewCard(LayoutKind.ChatList, "Chat list", "A list of chats", selected = true, onClick = {
            }, modifier = Modifier.weight(1f))
        }
    }
}

@LightDarkPreviews
@Composable
private fun LayoutPreview() = DemoTheme { LayoutSamples() }

/** The open drawer, as tall as a small phone. */
@Composable
internal fun DrawerSamples() {
    Box(Modifier.fillMaxWidth().height(640.dp)) { DrawerSample() }
}

/**
 * The Sidebar layout's drawer (D126, D145), [open] or closed over a chat: the name and New chat, the search, the
 * history, the places; open, it pushes the chat aside and dims it.
 */
@Composable
internal fun DrawerSample(open: Boolean = true) {
    DemoDrawer(
        open = open,
        onOpenChange = {},
        drawerContent = {
            DrawerHead("Llama Bro", DemoIcons.NewChat, "New chat", onAction = {})
            SearchField(
                "",
                {},
                "Search chats",
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = DemoSpacing.gutter)
                    .padding(top = DemoSpacing.compact, bottom = DemoSpacing.inline),
            )
            ChatHistoryList(
                listOf(
                    ChatHistoryGroup(
                        "Today",
                        listOf(
                            ChatHistoryEntry(1, "Portfolio bio", true, "2:14 pm"),
                            ChatHistoryEntry(2, "Trip plan", false, "9:40 am"),
                        ),
                    ),
                    ChatHistoryGroup("This week", listOf(ChatHistoryEntry(3, "What is a quant", false, "Wed"))),
                ),
                onClick = {},
                onLongClick = {},
                modifier = Modifier.weight(1f),
            )
            DrawerFoot {
                NavRow(DemoIcons.Models, "Models", onClick = {}, note = "3 on this phone")
                NavRow(DemoIcons.Settings, "Settings", onClick = {})
            }
        },
    ) {
        com.suhel.llamabro.demo.designsystem.components
            .EmptyLine("What's on your mind?")
    }
}

@LightDarkPreviews
@Composable
private fun DrawerPreview() = DemoTheme { DrawerSample() }

@LightDarkPreviews
@Composable
private fun DrawerClosedPreview() = DemoTheme { DrawerSample(open = false) }
