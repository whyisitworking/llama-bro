package com.suhel.llamabro.demo.ui.chat

import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import com.suhel.llamabro.demo.R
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
    MenuSheet(stringResource(R.string.chat_attach_title), items, onDismiss, Modifier.testTag("attach_menu"))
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
    stringResource(R.string.chat_attach_title),
    attachItems(useLibrary, onPhoto, onDocument, onUseLibrary, onDone),
    Modifier.testTag("attach_menu"),
)

@Composable
private fun attachItems(
    useLibrary: Boolean?,
    onPhoto: (() -> Unit)?,
    onDocument: () -> Unit,
    onUseLibrary: (Boolean) -> Unit,
    onDone: () -> Unit,
): List<MenuItem> =
    listOfNotNull(
        onPhoto?.let { photo ->
            MenuItem.Action(stringResource(R.string.chat_photo), DemoIcons.Image, {
                onDone()
                photo()
            })
        },
        MenuItem.Action(stringResource(R.string.chat_document), DemoIcons.Document, {
            onDone()
            onDocument()
        }, subtitle = stringResource(R.string.chat_document_kinds)),
        useLibrary?.let {
            MenuItem.Switch(
                stringResource(R.string.common_use_my_library),
                DemoIcons.Library,
                it,
                onUseLibrary,
                subtitle = stringResource(R.string.chat_use_library_detail),
                tag = "use_library",
            )
        },
    )
