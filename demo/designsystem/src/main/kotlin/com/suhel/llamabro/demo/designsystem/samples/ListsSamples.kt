package com.suhel.llamabro.demo.designsystem.samples

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.suhel.llamabro.demo.designsystem.components.AskInPlace
import com.suhel.llamabro.demo.designsystem.components.DemoIcons
import com.suhel.llamabro.demo.designsystem.components.DialogCard
import com.suhel.llamabro.demo.designsystem.components.DividerInset
import com.suhel.llamabro.demo.designsystem.components.GroupPlace
import com.suhel.llamabro.demo.designsystem.components.GroupRow
import com.suhel.llamabro.demo.designsystem.components.GroupedList
import com.suhel.llamabro.demo.designsystem.components.ListRow
import com.suhel.llamabro.demo.designsystem.components.NavRow
import com.suhel.llamabro.demo.designsystem.components.Notice
import com.suhel.llamabro.demo.designsystem.components.RowQuestion
import com.suhel.llamabro.demo.designsystem.components.SectionLabel
import com.suhel.llamabro.demo.designsystem.components.SectionNote
import com.suhel.llamabro.demo.designsystem.components.SheetFrame
import com.suhel.llamabro.demo.designsystem.components.StatusPill
import com.suhel.llamabro.demo.designsystem.components.SwipeToRemove
import com.suhel.llamabro.demo.designsystem.components.TextAction
import com.suhel.llamabro.demo.designsystem.foundation.DemoTheme
import com.suhel.llamabro.demo.designsystem.layout.Section
import com.suhel.llamabro.demo.designsystem.patterns.chat.ChatHistoryEntry
import com.suhel.llamabro.demo.designsystem.patterns.chat.ChatHistoryGroup
import com.suhel.llamabro.demo.designsystem.patterns.chat.ChatHistoryList
import com.suhel.llamabro.demo.designsystem.patterns.chat.ChatRow
import com.suhel.llamabro.demo.designsystem.patterns.chat.SidebarChatRow
import com.suhel.llamabro.demo.designsystem.patterns.models.FitLevel
import com.suhel.llamabro.demo.designsystem.patterns.models.ModelRow
import com.suhel.llamabro.demo.designsystem.patterns.sheets.ChoiceBody

/**
 * Section labels, notes (one with an action), notices, a status pill, the drawer's places and rows, the chat list and
 * the chat rows; the switcher sheet and the quant table are [ListsSheetSamples].
 */
@Composable
internal fun ListsSamples() {
    SampleFrame {
        SectionLabel("Picked for your phone", action = TextAction("What's a model?") {})
        SectionLabel("On this phone", note = "6.1 GB · 120 GB free")
        SectionNote("Changing this reloads the model.")
        // a label's note with its way back: the search's filters, named, and Reset (models-search design §5)
        SectionLabel("From Hugging Face")
        SectionNote("Newest · Any size · Sees images", action = TextAction("Reset") {})
        // a condition that may pass has no lead; a loss does
        Notice("Couldn't reach Hugging Face.", action = TextAction("Try again") {})
        Notice("It has no text.", lead = "Couldn't add Scan 0412.pdf.")
        Notice("No models match \"llama 70b\".")
        StatusPill("On this phone")
        GroupedList {
            row { ListRow("Models", leading = DemoIcons.Models, trailing = "3 on this phone", onClick = {}) }
        }
        // the sidebar's places and history (D126)
        NavRow(DemoIcons.Models, "Models", onClick = {}, note = "3 on this phone")
        SidebarChatRow("Explain mixture of experts", trailing = "11:02 am")
        ChatHistoryList(
            listOf(
                ChatHistoryGroup(
                    "Today",
                    listOf(
                        ChatHistoryEntry(1, "Portfolio bio", true, "2:14 pm"),
                        ChatHistoryEntry(2, "Monstera brown edges", false, "9:40 am"),
                    ),
                ),
            ),
            onClick = {},
            onLongClick = {},
            modifier = Modifier.height(180.dp),
        )
        Column {
            ChatRow(
                "W",
                "Portfolio bio",
                "9:38",
                "Gemma 3 4B: Here's a tighter version that leads with…",
                fromUser = false,
            )
            ChatRow("S", "Monstera brown edges", "8:02", "You: what about the soil?", fromUser = true)
            ChatRow("D", "CV for the design role", "Tue", "Deep: The 2021 gap reads fine if you…", fromUser = false)
        }
    }
}

/** The chat's model switcher (models-page design §7) and the Advanced quant table of models.html. */
@Composable
internal fun ListsSheetSamples() {
    SampleFrame {
        SheetFrame {
            ChoiceBody("Models") {
                list("On this phone", DividerInset.Choice) {
                    for ((name, state) in listOf("Qwen3.5 0.8B" to null, "Gemma 3 4B" to "Default")) {
                        row {
                            ModelRow(
                                name,
                                FitLevel.Well,
                                "Runs well",
                                maker = "Google",
                                size = "3.4 GB",
                                state = state,
                                capabilities = listOf(DemoIcons.CapabilityImages to "Sees images"),
                                fact = null,
                                onClick = {},
                                onLongClick = {},
                                onInfo = {},
                                selected = state == null,
                            )
                        }
                    }
                }
                list { row { ListRow("Get more models", leading = DemoIcons.Plus, chevron = true, onClick = {}) } }
            }
        }
    }
}

/** The sidebar's places: one with a note, one without. At large font the note is under its place's name. */
@Composable
internal fun NavRowSamples() {
    SampleFrame {
        Column {
            NavRow(DemoIcons.Models, "Models", onClick = {}, note = "3 on this phone")
            NavRow(DemoIcons.Library, "Library", onClick = {})
            NavRow(DemoIcons.Serve, "Server", onClick = {}, note = "Serving")
        }
    }
}

@LightDarkPreviews
@Composable
private fun ListsPreview() = DemoTheme { ListsSamples() }

@LightDarkPreviews
@Composable
private fun ListsSheetPreview() = DemoTheme { ListsSheetSamples() }

/** Removing a model: the row you swipe (here at rest) and what it asks in its place; then a pop-up. */
@Composable
internal fun RemovalSamples() {
    SampleFrame {
        SwipeToRemove(label = "Remove", onRemove = {}) {
            GroupRow(GroupPlace.Only) {
                ModelRow(
                    "Qwen3.5 4B",
                    FitLevel.Well,
                    "Runs well",
                    maker = "Qwen",
                    size = "2.8 GB",
                    state = null,
                    capabilities = listOf(DemoIcons.CapabilityThinks to "Thinks"),
                    fact = null,
                    onClick = {},
                )
            }
        }
        GroupRow(GroupPlace.Only) {
            val question =
                RowQuestion(
                    "Remove Qwen3.5 4B?",
                    TextAction("Remove") {},
                    onCancel = {},
                    detail = "This frees 2.8 GB. You can get it again from Hugging Face.",
                )
            AskInPlace(question) {}
        }
        // a pop-up only explains, or asks what no row can
        DialogCard(
            title = "Pair a computer?",
            text = "It asks for this phone's key.",
            confirmLabel = "Approve",
            onConfirm = {},
            cancellable = true,
            onDismiss = {},
        )
    }
}

@LightDarkPreviews
@Composable
private fun RemovalPreview() = DemoTheme { RemovalSamples() }
