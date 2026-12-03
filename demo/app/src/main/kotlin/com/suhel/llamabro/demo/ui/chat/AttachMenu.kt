package com.suhel.llamabro.demo.ui.chat

import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import com.suhel.llamabro.demo.designsystem.components.DemoIcons
import com.suhel.llamabro.demo.designsystem.patterns.sheets.MenuBody
import com.suhel.llamabro.demo.designsystem.patterns.sheets.MenuItem
import com.suhel.llamabro.demo.designsystem.patterns.sheets.MenuSheet

/**
 * What the message bar's **+** opens: a photo when the model can see one ([onPhoto] isn't null, D246), a document,
 * and, once the library has a document ([useLibrary] isn't null, docs/design/rag.md), "Use my library", saved with the
 * chat.
 */
@Composable
fun AttachMenu(
    useLibrary: Boolean?,
    onPhoto: (() -> Unit)?,
    onDocument: () -> Unit,
    onUseLibrary: (Boolean) -> Unit,
    onDismiss: () -> Unit,
) {
    val items = attachItems(useLibrary, onPhoto, onDocument, onUseLibrary, onDismiss)
    MenuSheet(ATTACH_TITLE, items, onDismiss, Modifier.testTag("attach_menu"))
}

/** The sheet's contents, without the window: a pick closes it, and the library's switch doesn't. */
@Composable
fun ColumnScope.AttachMenuContent(
    useLibrary: Boolean?,
    onPhoto: (() -> Unit)?,
    onDocument: () -> Unit,
    onUseLibrary: (Boolean) -> Unit,
    onDone: () -> Unit,
) = MenuBody(
    ATTACH_TITLE,
    attachItems(useLibrary, onPhoto, onDocument, onUseLibrary, onDone),
    Modifier.testTag("attach_menu"),
)

private fun attachItems(
    useLibrary: Boolean?,
    onPhoto: (() -> Unit)?,
    onDocument: () -> Unit,
    onUseLibrary: (Boolean) -> Unit,
    onDone: () -> Unit,
): List<MenuItem> =
    listOfNotNull(
        onPhoto?.let { photo ->
            MenuItem.Action("Photo", DemoIcons.Image, {
                onDone()
                photo()
            })
        },
        MenuItem.Action("Document", DemoIcons.Document, {
            onDone()
            onDocument()
        }, subtitle = "PDF, text or Markdown"),
        useLibrary?.let {
            MenuItem.Switch(
                "Use my library",
                DemoIcons.Library,
                it,
                onUseLibrary,
                subtitle = "Answers from your documents, with their sources",
                tag = "use_library",
            )
        },
    )

private const val ATTACH_TITLE = "Add to your message"
