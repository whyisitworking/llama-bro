package com.suhel.llamabro.demo.ui.chat

import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import com.suhel.llamabro.demo.designsystem.components.DemoIcons
import com.suhel.llamabro.demo.designsystem.components.DemoSheet
import com.suhel.llamabro.demo.designsystem.components.GroupedList
import com.suhel.llamabro.demo.designsystem.components.ListRow
import com.suhel.llamabro.demo.designsystem.components.SheetHeader
import com.suhel.llamabro.demo.designsystem.components.SwitchRow

/**
 * What the message bar's **+** opens: a photo, a document, and, once the library has a document ([useLibrary] isn't
 * null, docs/design/rag.md), "Use my library", saved with the chat.
 */
@Composable
fun AttachMenu(
    useLibrary: Boolean?,
    onPhoto: () -> Unit,
    onDocument: () -> Unit,
    onUseLibrary: (Boolean) -> Unit,
    onDismiss: () -> Unit,
) {
    DemoSheet(onDismissRequest = onDismiss) {
        AttachMenuContent(useLibrary, onPhoto, onDocument, onUseLibrary, onDismiss)
    }
}

/** The sheet's contents, without the window: a pick closes it, and the library's switch doesn't. */
@Composable
fun ColumnScope.AttachMenuContent(
    useLibrary: Boolean?,
    onPhoto: () -> Unit,
    onDocument: () -> Unit,
    onUseLibrary: (Boolean) -> Unit,
    onDone: () -> Unit,
) {
    SheetHeader("Add to your message")
    GroupedList(Modifier.testTag("attach_menu")) {
        row {
            ListRow(
                title = "Photo",
                leading = DemoIcons.Image,
                onClick = {
                    onDone()
                    onPhoto()
                },
            )
        }
        row {
            ListRow(
                title = "Document",
                subtitle = "PDF, text or Markdown",
                leading = DemoIcons.Document,
                onClick = {
                    onDone()
                    onDocument()
                },
            )
        }
        if (useLibrary != null) {
            row {
                SwitchRow(
                    title = "Use my library",
                    checked = useLibrary,
                    onCheckedChange = onUseLibrary,
                    modifier = Modifier.testTag("use_library"),
                    subtitle = "Answers from your documents, with their sources",
                )
            }
        }
    }
}
