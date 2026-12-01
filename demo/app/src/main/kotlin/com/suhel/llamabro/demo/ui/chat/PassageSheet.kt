package com.suhel.llamabro.demo.ui.chat

import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import com.suhel.llamabro.demo.designsystem.patterns.sheets.ReadingBody
import com.suhel.llamabro.demo.designsystem.patterns.sheets.ReadingPart
import com.suhel.llamabro.demo.designsystem.patterns.sheets.ReadingSheet
import com.suhel.llamabro.demo.ui.copyToClipboard

/**
 * A reply's source (docs/design/rag.md): the document's title and the headings above the passage, then the passage
 * highlighted in the text around it, or alone when its document is gone. The text is Markdown, drawn as a model's page
 * is, quiet; it scrolls when long.
 */
@Composable
fun PassageSheet(view: PassageView, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val onCopyCode = { code: String -> copyToClipboard(context, code) }
    ReadingSheet(view.heading, view.path, rememberParts(view), onCopyCode, onDismiss, PASSAGE)
}

/** The sheet's contents, without the window. */
@Composable
fun ColumnScope.PassageSheetContent(view: PassageView) {
    val context = LocalContext.current
    ReadingBody(view.heading, view.path, rememberParts(view), { copyToClipboard(context, it) }, PASSAGE)
}

private val PassageView.heading: String get() = number?.let { "[$it] " }.orEmpty() + title

/**
 * Three runs of Markdown, so the passage is marked as a block, as what the reply read, and what is around it is quiet.
 * The runs join as blocks do, a block gap apart.
 */
@Composable
private fun rememberParts(view: PassageView): List<ReadingPart> =
    remember(view) {
        listOfNotNull(
            view.before.takeIf { it.isNotBlank() }?.let { ReadingPart.Markdown(Markdown.parsePage(it), quiet = true) },
            ReadingPart.Passage(Markdown.parsePage(view.passage)),
            view.after.takeIf { it.isNotBlank() }?.let { ReadingPart.Markdown(Markdown.parsePage(it), quiet = true) },
        )
    }

private const val PASSAGE = "passage"
