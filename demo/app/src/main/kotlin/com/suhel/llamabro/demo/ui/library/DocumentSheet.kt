package com.suhel.llamabro.demo.ui.library

import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.ui.platform.LocalContext
import com.suhel.llamabro.demo.designsystem.patterns.chat.MarkdownBlocks
import com.suhel.llamabro.demo.designsystem.patterns.sheets.ReadingBody
import com.suhel.llamabro.demo.designsystem.patterns.sheets.ReadingPart
import com.suhel.llamabro.demo.designsystem.patterns.sheets.ReadingSheet
import com.suhel.llamabro.demo.text.UiText
import com.suhel.llamabro.demo.text.resolve
import com.suhel.llamabro.demo.ui.copyToClipboard

/**
 * A document of the library, opened from its row: its [title], the file it came from ([source]), and its text as
 * Markdown ([blocks]; null when the text isn't kept, and [note] says so). [note] also says when only the start of a
 * long text is shown.
 */
@Immutable
data class DocumentView(val title: String, val source: String?, val blocks: MarkdownBlocks?, val note: UiText?)

/** A document's text, in the sheet a reply's source opens, as a reader (docs/design/rag.md): it scrolls when long. */
@Composable
fun DocumentSheet(view: DocumentView, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val onCopyCode = { code: String -> copyToClipboard(context, code) }
    ReadingSheet(view.title, view.source, view.parts, onCopyCode, onDismiss, DOCUMENT, view.note?.resolve())
}

/** The sheet's contents, without the window. */
@Composable
fun ColumnScope.DocumentSheetContent(view: DocumentView) {
    val context = LocalContext.current
    ReadingBody(view.title, view.source, view.parts, { copyToClipboard(context, it) }, DOCUMENT, view.note?.resolve())
}

private val DocumentView.parts: List<ReadingPart> get() = listOfNotNull(blocks?.let { ReadingPart.Markdown(it) })

private const val DOCUMENT = "document"
