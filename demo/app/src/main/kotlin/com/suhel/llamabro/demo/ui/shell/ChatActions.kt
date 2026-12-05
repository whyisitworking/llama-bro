package com.suhel.llamabro.demo.ui.shell

import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.res.stringResource
import com.suhel.llamabro.demo.R
import com.suhel.llamabro.demo.designsystem.components.DemoIcons
import com.suhel.llamabro.demo.designsystem.components.RowQuestion
import com.suhel.llamabro.demo.designsystem.components.TextAction
import com.suhel.llamabro.demo.designsystem.patterns.sheets.MenuBody
import com.suhel.llamabro.demo.designsystem.patterns.sheets.MenuField
import com.suhel.llamabro.demo.designsystem.patterns.sheets.MenuItem
import com.suhel.llamabro.demo.designsystem.patterns.sheets.MenuSheet

private enum class ChatActionsStep { Choosing, Renaming, AskingToDelete }

/**
 * What can be done to a stored chat, in one sheet titled with its name (D224): Rename, whose field takes the rows'
 * place, and Delete, which asks in its own row. A long press on the chat in either layout's list opens it, and so
 * does the chat's own top bar.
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
    val items =
        chatActions(
            title,
            asking = step == ChatActionsStep.AskingToDelete,
            onRename = { step = ChatActionsStep.Renaming },
            onAskDelete = { ask -> step = if (ask) ChatActionsStep.AskingToDelete else ChatActionsStep.Choosing },
            onDelete = { onDelete(chatId).also { onDismiss() } },
        )
    val field = renameField(name, { name = it }, onSave = { onRename(chatId, name).also { onDismiss() } })
    MenuSheet(title, items, onDismiss, field = field.takeIf { step == ChatActionsStep.Renaming })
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
) = MenuBody(title, chatActions(title, asking, onRename, onAskDelete, onDelete))

@Composable
private fun chatActions(
    title: String,
    asking: Boolean,
    onRename: () -> Unit,
    onAskDelete: (Boolean) -> Unit,
    onDelete: () -> Unit,
): List<MenuItem> {
    val question =
        RowQuestion(
            stringResource(R.string.shell_delete_question, title),
            TextAction(stringResource(R.string.shell_delete), onDelete),
            onCancel = { onAskDelete(false) },
            detail = stringResource(R.string.shell_delete_detail),
        )
    return listOf(
        MenuItem.Action(stringResource(R.string.shell_rename), DemoIcons.Edit, onRename),
        MenuItem.Action(
            stringResource(R.string.shell_delete),
            DemoIcons.Delete,
            { onAskDelete(true) },
            danger = true,
            question = question.takeIf { asking },
        ),
    )
}

/** The new [name] in a field for the chat called [title], and Save (not for a blank name). */
@Composable
fun ColumnScope.RenameContent(title: String, name: String, onName: (String) -> Unit, onSave: () -> Unit) =
    MenuBody(title, emptyList(), field = renameField(name, onName, onSave))

@Composable
private fun renameField(name: String, onName: (String) -> Unit, onSave: () -> Unit) =
    MenuField(
        name,
        onName,
        stringResource(R.string.shell_chat_name),
        TextAction(stringResource(R.string.common_save), onSave),
        canSave = name.isNotBlank(),
    )
