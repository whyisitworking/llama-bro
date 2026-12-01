package com.suhel.llamabro.demo.ui.library

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import com.suhel.llamabro.demo.designsystem.components.DemoSheet
import com.suhel.llamabro.demo.designsystem.components.SheetHeader
import com.suhel.llamabro.demo.designsystem.foundation.DemoSpacing
import com.suhel.llamabro.demo.designsystem.foundation.DemoType
import com.suhel.llamabro.demo.designsystem.foundation.LocalDemoColors
import com.suhel.llamabro.demo.designsystem.patterns.chat.MarkdownBlocks
import com.suhel.llamabro.demo.designsystem.patterns.chat.MarkdownText
import com.suhel.llamabro.demo.ui.copyToClipboard

/**
 * A document of the library, opened from its row: its [title], the file it came from ([source]), and its text as
 * Markdown ([blocks]; null when the text isn't kept, and [note] says so). [note] also says when only the start of a
 * long text is shown.
 */
@Immutable
data class DocumentView(val title: String, val source: String?, val blocks: MarkdownBlocks?, val note: String?)

/** A document's text, in the sheet a reply's source opens, as a reader (docs/design/rag.md): it scrolls when long. */
@Composable
fun DocumentSheet(view: DocumentView, onDismiss: () -> Unit) {
    DemoSheet(onDismissRequest = onDismiss, expandable = true) { DocumentSheetContent(view) }
}

/** The sheet's contents, without the window. */
@Composable
fun ColumnScope.DocumentSheetContent(view: DocumentView) {
    val colors = LocalDemoColors.current
    // the header's row is taller than its title, which is gap enough over the line under it
    Column(Modifier.testTag("document_sheet")) {
        SheetHeader(view.title)
        view.source?.let { Text(it, color = colors.muted, style = DemoType.bodyMedium) }
    }
    val context = LocalContext.current
    // a reader, not a page under a card: the reply's heading roles and its body in the ink (§8.10)
    view.blocks?.let {
        MarkdownText(
            it,
            onCopyCode = { code -> copyToClipboard(context, code) },
            modifier = Modifier.padding(top = DemoSpacing.block).testTag("document_text"),
            ink = colors.ink,
        )
    }
    view.note?.let { Text(it, Modifier.testTag("document_note"), color = colors.muted, style = DemoType.bodySmall) }
}
