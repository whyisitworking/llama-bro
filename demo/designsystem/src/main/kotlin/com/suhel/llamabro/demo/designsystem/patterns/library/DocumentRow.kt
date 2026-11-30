package com.suhel.llamabro.demo.designsystem.patterns.library

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import com.suhel.llamabro.demo.designsystem.R
import com.suhel.llamabro.demo.designsystem.components.ConfirmInPlace
import com.suhel.llamabro.demo.designsystem.components.DemoIcons
import com.suhel.llamabro.demo.designsystem.components.DownloadRing
import com.suhel.llamabro.demo.designsystem.components.IconAction
import com.suhel.llamabro.demo.designsystem.components.IconActionStyle
import com.suhel.llamabro.demo.designsystem.components.RowAction
import com.suhel.llamabro.demo.designsystem.components.TextAction
import com.suhel.llamabro.demo.designsystem.components.isTall
import com.suhel.llamabro.demo.designsystem.components.onFirstLine
import com.suhel.llamabro.demo.designsystem.components.rowAlignment
import com.suhel.llamabro.demo.designsystem.components.rowPadding
import com.suhel.llamabro.demo.designsystem.foundation.DemoSize
import com.suhel.llamabro.demo.designsystem.foundation.DemoSpacing
import com.suhel.llamabro.demo.designsystem.foundation.DemoType
import com.suhel.llamabro.demo.designsystem.foundation.LocalDemoColors
import com.suhel.llamabro.demo.designsystem.layout.isLargeText

/** What a [DocumentRow] shows, and the one trailing control that goes with it. */
@Immutable
sealed interface DocumentState {
    /**
     * In the library: the [detail] line ("Markdown · 6 passages") and a delete glyph that starts [removal]; [asking]
     * swaps the row for the question in place. A null [removal] draws no glyph: the library can't take a write now
     * (it is being rebuilt, or its embedder isn't on hand), so the row offers nothing that wouldn't work.
     */
    data class Ready(val detail: String, val removal: DocumentRemoval?, val asking: Boolean = false) : DocumentState

    /** Not added: the document's glyph in soft ink, the [lead] in the danger ink and the [reason] after it, and a ✕. */
    data class Failed(
        val lead: String,
        val reason: String,
        val onDismiss: () -> Unit,
        /** What a screen reader calls the ✕; null is "Clear the failed import of <title>". */
        val dismissLabel: String? = null,
    ) : DocumentState

    /**
     * A download that is not moving ([detail]: "Paused · 12 of 36 MB"): the ring frozen in the muted ink at [progress],
     * as the Models panel draws it, and the [action] ("Resume", "Try again") at the end, a text action on the text
     * edge.
     */
    data class Stalled(val detail: String, val progress: Float, val action: TextAction) : DocumentState

    /** Work under way on a row, in a ring where the glyph is, with a ✕ that stops it. */
    sealed interface Underway : DocumentState {
        val detail: String

        /** What the ✕ does; null when the work can't be stopped, and the row has no ✕. */
        val onCancel: (() -> Unit)?

        /** What a screen reader calls the ✕; null is "Stop adding <title>". */
        val cancelLabel: String?
    }

    /** Being added: a ring at [progress] (0 to 1), the [detail] ("Reading page 3 of 12"), a ✕. */
    data class Adding(
        override val detail: String,
        val progress: Float,
        override val onCancel: (() -> Unit)?,
        override val cancelLabel: String? = null,
    ) : Underway

    /** Queued behind another: an empty ring that announces no progress, the [detail] ("Waiting"), a ✕. */
    data class Waiting(
        override val detail: String,
        override val onCancel: (() -> Unit)?,
        override val cancelLabel: String? = null,
    ) : Underway
}

/**
 * What removing a ready document asks and does: [ask] is the delete glyph's tap, then [question] over its [detail] with
 * [cancel] and [confirm] (the filled danger button).
 */
@Immutable
data class DocumentRemoval(
    val ask: () -> Unit,
    val question: String,
    val detail: String,
    val confirm: TextAction,
    val cancel: () -> Unit,
)

/**
 * A document in the Library (D218), in a [com.suhel.llamabro.demo.designsystem.components.GroupedList] whose dividers
 * start on the text ([com.suhel.llamabro.demo.designsystem.components.DividerInset.Text]): a 24 dp slot with the
 * document's glyph (a ring while it is being added), the [title] over one muted line, and one icon button at the end,
 * which is named for its document for a screen reader ("Remove Fern care guide", "Stop adding Fern care guide").
 * The glyph and the words are one node for a screen reader; the button is its own. A long [title] wraps to three lines
 * and at large font the words wrap beside the button, which keeps its 48 dp. Removal asks in place, on the text's line,
 * with no dialog (D185). The Library's rule for removing is here: a document is removed with a delete glyph, the one
 * embedder model with a text action. A ready document with an [onOpen] is a button on its words ("Open"): it reads the
 * document, and the delete glyph beside it stays its own button.
 */
@Composable
fun DocumentRow(title: String, state: DocumentState, modifier: Modifier = Modifier, onOpen: (() -> Unit)? = null) {
    val removal = (state as? DocumentState.Ready)?.removal
    if (state is DocumentState.Ready && removal != null) {
        ConfirmInPlace(
            asking = state.asking,
            question = removal.question,
            confirm = removal.confirm,
            onCancel = removal.cancel,
            modifier = modifier,
            detail = removal.detail,
            questionInset = DemoSpacing.textStart,
        ) { DocumentLine(title, state, onOpen) }
    } else {
        Box(modifier) { DocumentLine(title, state, onOpen) }
    }
}

@Composable
private fun DocumentLine(title: String, state: DocumentState, onOpen: (() -> Unit)?) {
    val colors = LocalDemoColors.current
    val large = isLargeText()
    var titleLines by remember { mutableIntStateOf(1) }
    var detailLines by remember { mutableIntStateOf(1) }
    // past two lines of text the glyph and the button stay by the first line instead of centring on all of them
    val tall = isTall(titleLines + detailLines)
    val top = rowAlignment(tall)
    // a text action ends on the text edge, 16 dp (the row's inset) and its button's own 8 dp from the card; an icon
    // button's drawing is brought there by [TrailingIconEnd]
    val stalled = state as? DocumentState.Stalled
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = DemoSize.rowTwoLine)
            .padding(
                start = DemoSpacing.item,
                end = if (stalled != null) DemoSpacing.item else TrailingIconEnd,
                top = rowPadding(tall),
                bottom = rowPadding(tall),
            ),
        verticalAlignment = top,
        horizontalArrangement = Arrangement.spacedBy(DemoSpacing.block),
    ) {
        Row(
            Modifier
                .weight(1f)
                .then(
                    if (onOpen != null && state is DocumentState.Ready) {
                        Modifier.clickable(onClickLabel = stringResource(R.string.ds_open_document), onClick = onOpen)
                    } else {
                        Modifier
                    },
                ).semantics(mergeDescendants = true) {},
            verticalAlignment = top,
            horizontalArrangement = Arrangement.spacedBy(DemoSpacing.item),
        ) {
            Box(Modifier.size(DemoSize.icon), contentAlignment = Alignment.Center) { Leading(state) }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(DemoSpacing.inline)) {
                Text(
                    title,
                    color = colors.ink,
                    style = DemoType.title,
                    maxLines = TITLE_LINES,
                    overflow = TextOverflow.Ellipsis,
                    onTextLayout = { titleLines = it.lineCount },
                )
                Text(
                    detail(state),
                    color = colors.muted,
                    style = DemoType.bodyMedium,
                    // a stopped download says why and how much is kept: a sentence that must not be cut
                    maxLines =
                        if (stalled != null) {
                            Int.MAX_VALUE
                        } else if (large) {
                            DETAIL_LINES_LARGE
                        } else {
                            DETAIL_LINES
                        },
                    overflow = TextOverflow.Ellipsis,
                    onTextLayout = { detailLines = it.lineCount },
                )
                // at large font a text action moves under the words, which keep the width
                if (stalled != null && large) RowAction(stalled.action)
            }
        }
        if (stalled != null) {
            if (!large) Box(Modifier.onFirstLine(tall)) { RowAction(stalled.action) }
        } else {
            Trailing(title, state, tall)
        }
    }
}

@Composable
private fun Leading(state: DocumentState) {
    val colors = LocalDemoColors.current
    when (state) {
        is DocumentState.Ready -> Icon(DemoIcons.Document, null, Modifier.size(DemoSize.icon), tint = colors.ink)

        is DocumentState.Failed -> Icon(DemoIcons.Document, null, Modifier.size(DemoSize.icon), tint = colors.soft)

        is DocumentState.Adding -> DownloadRing(state.progress, size = DemoSize.rowRing)

        // empty, and not 0%: the words say it is waiting
        is DocumentState.Waiting -> DownloadRing(0f, Modifier.clearAndSetSemantics {}, size = DemoSize.rowRing)

        is DocumentState.Stalled -> DownloadRing(state.progress, size = DemoSize.rowRing, frozen = true)
    }
}

@Composable
private fun detail(state: DocumentState): AnnotatedString {
    val danger = LocalDemoColors.current.danger
    return when (state) {
        is DocumentState.Failed -> {
            buildAnnotatedString {
                withStyle(SpanStyle(color = danger)) { append(state.lead) }
                append(" ")
                append(state.reason)
            }
        }

        is DocumentState.Ready -> {
            AnnotatedString(state.detail)
        }

        is DocumentState.Underway -> {
            AnnotatedString(state.detail)
        }

        is DocumentState.Stalled -> {
            AnnotatedString(state.detail)
        }
    }
}

@Composable
private fun Trailing(title: String, state: DocumentState, tall: Boolean) {
    val (icon, label, onClick) =
        when (state) {
            is DocumentState.Ready -> {
                val removal = state.removal ?: return
                Triple(DemoIcons.Delete, stringResource(R.string.ds_remove_document, title), removal.ask)
            }

            is DocumentState.Failed -> {
                Triple(
                    DemoIcons.Close,
                    state.dismissLabel ?: stringResource(R.string.ds_dismiss_failed_import, title),
                    state.onDismiss,
                )
            }

            // the action is drawn by the row, not here
            is DocumentState.Stalled -> {
                return
            }

            is DocumentState.Underway -> {
                val cancel = state.onCancel ?: return
                Triple(DemoIcons.Close, state.cancelLabel ?: stringResource(R.string.ds_cancel_import, title), cancel)
            }
        }
    IconAction(icon, label, onClick, Modifier.onFirstLine(tall), style = IconActionStyle.Muted)
}

/**
 * Where the row stops short of its card's edge so that an icon button's drawing ends where a text action's words do. A
 * text action in a [com.suhel.llamabro.demo.designsystem.components.ListRow] ends 16 dp (the row's inset) plus 8 dp
 * (the button's own padding) in; the icon button's box is 12 dp wider than its 24 dp glyph on each side, and the
 * glyph's drawing is [DemoSize.trailingGlyphInset] short of its box.
 */
private val TrailingIconEnd =
    DemoSpacing.item + DemoSpacing.block - (DemoSize.target - DemoSize.icon) / 2 - DemoSize.trailingGlyphInset

/** A title wraps rather than give way; past this many lines it ellipsises. */
private const val TITLE_LINES = 3

/** The detail's lines before it ellipsises, at normal and at large font. */
private const val DETAIL_LINES = 2
private const val DETAIL_LINES_LARGE = 3
