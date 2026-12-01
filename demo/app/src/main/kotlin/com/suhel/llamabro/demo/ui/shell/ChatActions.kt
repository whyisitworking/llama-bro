package com.suhel.llamabro.demo.ui.shell

import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import com.suhel.llamabro.demo.designsystem.components.ConfirmInPlace
import com.suhel.llamabro.demo.designsystem.components.DemoIcons
import com.suhel.llamabro.demo.designsystem.components.DemoSheet
import com.suhel.llamabro.demo.designsystem.components.GroupedList
import com.suhel.llamabro.demo.designsystem.components.ListRow
import com.suhel.llamabro.demo.designsystem.components.ListRowTitle
import com.suhel.llamabro.demo.designsystem.components.PrimaryButton
import com.suhel.llamabro.demo.designsystem.components.TextAction
import com.suhel.llamabro.demo.designsystem.components.TextArea
import com.suhel.llamabro.demo.designsystem.foundation.DemoSpacing

private enum class ChatActionsStep { Choosing, Renaming, AskingToDelete }

/**
 * What can be done to a stored chat, in one sheet (D224): Rename, whose field takes the rows' place, and Delete, which
 * asks in its own row. A long press on the chat in either layout's list opens it, and so does the chat's own top bar.
 * A rotation keeps its step, and closing it forgets the step. Only the question's Delete calls [onDelete].
 */
@Composable
fun ChatActionsSheet(
    chatId: Long,
    title: String,
    onDismiss: () -> Unit,
    onRename: (Long, String) -> Unit,
    onDelete: (Long) -> Unit,
) {
    var step by rememberSaveable(chatId) { mutableStateOf(ChatActionsStep.Choosing) }
    var name by rememberSaveable(chatId) { mutableStateOf(title) }
    DemoSheet(onDismissRequest = onDismiss) {
        if (step == ChatActionsStep.Renaming) {
            RenameContent(name, { name = it }, onSave = { onRename(chatId, name).also { onDismiss() } })
        } else {
            ActionsContent(
                title,
                asking = step == ChatActionsStep.AskingToDelete,
                onRename = { step = ChatActionsStep.Renaming },
                onAskDelete = { ask ->
                    step = if (ask) ChatActionsStep.AskingToDelete else ChatActionsStep.Choosing
                },
                onDelete = { onDelete(chatId).also { onDismiss() } },
            )
        }
    }
}

/**
 * Rename and Delete for the chat called [title]. While [asking], Delete's row is its question; [onAskDelete] opens it
 * (true) and cancels it (false), and [onDelete] is its answer. What it says goes is true of any chat, with photos and
 * recordings or without.
 */
@Composable
fun ColumnScope.ActionsContent(
    title: String,
    asking: Boolean,
    onRename: () -> Unit,
    onAskDelete: (Boolean) -> Unit,
    onDelete: () -> Unit,
) {
    GroupedList {
        row { ListRow("Rename", leading = DemoIcons.Edit, onClick = onRename) }
        row {
            ConfirmInPlace(
                asking = asking,
                question = "Delete “$title”?",
                confirm = TextAction("Delete", onDelete),
                onCancel = { onAskDelete(false) },
                detail = "Its messages go, with any photos and recordings in them.",
                questionInset = DemoSpacing.textStart,
            ) {
                ListRow(
                    "Delete",
                    leading = DemoIcons.Delete,
                    onClick = { onAskDelete(true) },
                    titleKind = ListRowTitle.Danger,
                )
            }
        }
    }
}

/** The chat's name in a field, and Save (not for a blank name). */
@Composable
fun ColumnScope.RenameContent(title: String, onTitle: (String) -> Unit, onSave: () -> Unit) {
    TextArea(title, onTitle, "Chat name", Modifier.fillMaxWidth(), minLines = 1)
    PrimaryButton("Save", onClick = onSave, enabled = title.isNotBlank(), modifier = Modifier.fillMaxWidth())
}
