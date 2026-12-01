package com.suhel.llamabro.demo.designsystem.patterns.chat

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.unit.LayoutDirection
import com.suhel.llamabro.demo.designsystem.R
import com.suhel.llamabro.demo.designsystem.components.DemoIcons
import com.suhel.llamabro.demo.designsystem.components.IconAction
import com.suhel.llamabro.demo.designsystem.components.IconActionStyle
import com.suhel.llamabro.demo.designsystem.foundation.DemoColors
import com.suhel.llamabro.demo.designsystem.foundation.DemoShapes
import com.suhel.llamabro.demo.designsystem.foundation.DemoSpacing
import com.suhel.llamabro.demo.designsystem.foundation.DemoType
import com.suhel.llamabro.demo.designsystem.foundation.LocalDemoColors
import com.suhel.llamabro.demo.designsystem.foundation.subtleFill
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.withContext

/** A part of some code, from [start] until [end], and what it is. */
@Immutable
data class CodeMark(val start: Int, val end: Int, val kind: Kind) {
    enum class Kind { Keyword, Text, Number, Comment }
}

/** Finds the parts of code to colour, off the main thread; none for a language it doesn't know. */
fun interface CodeMarker {
    fun marks(code: String, language: String?): List<CodeMark>
}

/** What colours code blocks: the app's. Without one, as in previews, code is plain. */
val LocalCodeMarker = staticCompositionLocalOf<CodeMarker?> { null }

private class Marked(val code: String, val marks: List<CodeMark>)

/**
 * [code] with its parts coloured. One version at a time is marked, off the main thread, and those that came meanwhile
 * are skipped but the last, so code that grows with every token never queues up work. While it grows, the part marked
 * last keeps its colours; code that is replaced is plain until it is marked.
 */
@Composable
private fun colouredCode(code: String, language: String?): AnnotatedString {
    val marker = LocalCodeMarker.current
    val colors = LocalDemoColors.current
    val latest by rememberUpdatedState(code)
    val marked by produceState<Marked?>(null, marker, language) {
        value = null
        if (marker != null) {
            snapshotFlow { latest }.conflate().collect { text ->
                value = Marked(text, withContext(Dispatchers.Default) { marker.marks(text, language) })
            }
        }
    }
    return remember(code, marked, colors) {
        val marks = marked?.takeIf { code.startsWith(it.code) }?.marks.orEmpty()
        AnnotatedString(
            code,
            marks.map { AnnotatedString.Range(SpanStyle(color = it.kind.ink(colors)), it.start, it.end) },
        )
    }
}

private fun CodeMark.Kind.ink(colors: DemoColors): Color =
    when (this) {
        CodeMark.Kind.Keyword -> colors.codeKeyword
        CodeMark.Kind.Text -> colors.greatInk
        CodeMark.Kind.Number -> colors.codeNumber
        CodeMark.Kind.Comment -> colors.muted
    }

/**
 * A code block: the [language] (or "Code") and a copy action over the code in monospace, on a fill one step off the
 * canvas, scrolling sideways instead of wrapping. Its keywords, text, numbers and comments are coloured by what
 * [LocalCodeMarker] finds.
 */
@Composable
fun CodeBlock(code: String, onCopy: () -> Unit, modifier: Modifier = Modifier, language: String? = null) {
    val colors = LocalDemoColors.current
    Column(
        modifier
            .fillMaxWidth()
            .background(colors.subtleFill, DemoShapes.codeBlock)
            .padding(start = DemoSpacing.item, bottom = DemoSpacing.item),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                language ?: stringResource(R.string.ds_code),
                Modifier.weight(1f),
                color = colors.muted,
                style = DemoType.labelSmall,
            )
            IconAction(
                icon = DemoIcons.Copy,
                label = stringResource(R.string.ds_copy),
                onClick = onCopy,
                style = IconActionStyle.Muted,
            )
        }
        // code reads left to right whatever the page's direction: in RTL it would start scrolled to its far end
        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
            Text(
                colouredCode(code, language),
                Modifier.horizontalScroll(rememberScrollState()).padding(end = DemoSpacing.item),
                color = colors.ink,
                style = DemoType.code,
                softWrap = false,
            )
        }
    }
}
