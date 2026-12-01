package com.suhel.llamabro.demo.ui.chat

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.Dp
import com.suhel.llamabro.demo.designsystem.components.DemoSheet
import com.suhel.llamabro.demo.designsystem.components.SheetHeader
import com.suhel.llamabro.demo.designsystem.foundation.DemoShapes
import com.suhel.llamabro.demo.designsystem.foundation.DemoSpacing
import com.suhel.llamabro.demo.designsystem.foundation.DemoType
import com.suhel.llamabro.demo.designsystem.foundation.LocalDemoColors
import com.suhel.llamabro.demo.designsystem.patterns.chat.MarkdownText
import com.suhel.llamabro.demo.ui.copyToClipboard

/**
 * A reply's source (docs/design/rag.md): the document's title and the headings above the passage, then the passage
 * highlighted in the text around it, or alone when its document is gone. The text is Markdown, drawn as a model's page
 * is, quiet; it scrolls when long.
 */
@Composable
fun PassageSheet(view: PassageView, onDismiss: () -> Unit) {
    DemoSheet(onDismissRequest = onDismiss, expandable = true) { PassageSheetContent(view) }
}

/** The sheet's contents, without the window. */
@Composable
fun ColumnScope.PassageSheetContent(view: PassageView) {
    val colors = LocalDemoColors.current
    // the header's row is taller than its title, which is gap enough over the line under it
    Column(Modifier.testTag("passage_sheet")) {
        SheetHeader(view.number?.let { "[$it] " }.orEmpty() + view.title)
        view.path?.let { Text(it, color = colors.muted, style = DemoType.bodyMedium) }
    }
    val context = LocalContext.current
    val onCopyCode = { code: String -> copyToClipboard(context, code) }
    // three runs of Markdown, so the passage can be marked as a block: the surroundings quiet, the passage in the
    // ink on the soft accent as what the reply read. The runs join as blocks do, a block gap apart
    val parts = remember(view) { listOf(view.before, view.passage, view.after).map { Markdown.parsePage(it) } }
    Column(
        Modifier.padding(top = DemoSpacing.block).testTag("passage_text"),
        verticalArrangement = Arrangement.spacedBy(DemoSpacing.block),
    ) {
        if (view.before.isNotBlank()) MarkdownText(parts[0], onCopyCode, page = true)
        // the box reaches into the gutter, so the words stay on the column the rest of the sheet's text is on
        MarkdownText(
            parts[1],
            onCopyCode,
            Modifier.bleed(DemoSpacing.block).background(colors.accentSoft, DemoShapes.card).padding(DemoSpacing.block),
            page = true,
            ink = colors.ink,
        )
        if (view.after.isNotBlank()) MarkdownText(parts[2], onCopyCode, page = true)
    }
}

/** Makes the content [by] wider on each side, drawn past its column and centred on it. */
private fun Modifier.bleed(by: Dp): Modifier =
    layout { measurable, constraints ->
        val extra = by.roundToPx()
        val placeable = measurable.measure(constraints.copy(maxWidth = constraints.maxWidth + 2 * extra, minWidth = 0))
        layout(constraints.maxWidth, placeable.height) { placeable.place(-extra, 0) }
    }
