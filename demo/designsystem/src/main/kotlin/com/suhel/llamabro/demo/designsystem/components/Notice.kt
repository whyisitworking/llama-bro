package com.suhel.llamabro.demo.designsystem.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import com.suhel.llamabro.demo.designsystem.R
import com.suhel.llamabro.demo.designsystem.foundation.DemoSize
import com.suhel.llamabro.demo.designsystem.foundation.DemoSpacing
import com.suhel.llamabro.demo.designsystem.foundation.DemoType
import com.suhel.llamabro.demo.designsystem.foundation.LocalDemoColors
import com.suhel.llamabro.demo.designsystem.layout.isLargeText

/**
 * An error, an empty list or a search with no results (models-page design §5, "Notices"): one plain bodyMedium line
 * where the content would be, in the muted ink, and its [action] ("Try again", "OK") as a text action of the standard
 * height at the line's end, as [LimitLine]'s is (C2), its words ending on the text edge ([DemoSpacing.textEdge]): one
 * layout for every notice, so an action never lands after the text's last word on one screen and at the line's end on
 * another. [inset] starts the line at the inner inset, like [SectionLabel] and a list's rows' text; false puts it on
 * the gutter, where a sheet's own lines start. A notice for something lost starts with a [lead], a complete short
 * sentence in the danger ink ("Couldn't add Scan 0412.pdf."), then a space and the [text] in the muted one; a condition
 * that may pass (Hugging Face being unreachable) has no lead. Never the hero serif and never centred in empty space. At
 * large font the action moves under the line, so the words keep the width. A message that only needs closing has
 * [onClose] instead of an action: one ✕, at every font size.
 */
@Composable
fun Notice(
    text: String,
    modifier: Modifier = Modifier,
    action: TextAction? = null,
    inset: Boolean = true,
    lead: String? = null,
    onClose: (() -> Unit)? = null,
) {
    val colors = LocalDemoColors.current
    val line = @Composable { textModifier: Modifier ->
        Text(
            buildAnnotatedString {
                if (lead != null) {
                    withStyle(SpanStyle(color = colors.danger)) { append(lead) }
                    append(" ")
                }
                append(text)
            },
            textModifier,
            color = colors.muted,
            style = DemoType.bodyMedium,
        )
    }
    val edge = modifier.fillMaxWidth().padding(start = if (inset) DemoSpacing.item else 0.dp)
    when {
        onClose != null -> {
            Row(
                edge.heightIn(min = DemoSize.button),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(DemoSpacing.block),
            ) {
                line(Modifier.weight(1f))
                CloseAction(onClose)
            }
        }

        action == null -> {
            // without an action the line is a button's height too, so a notice that gains one doesn't move the content
            Row(edge.heightIn(min = DemoSize.button), verticalAlignment = Alignment.CenterVertically) {
                line(Modifier)
            }
        }

        isLargeText() -> {
            Column(edge, verticalArrangement = Arrangement.spacedBy(DemoSpacing.inline)) {
                line(Modifier)
                LinkUnder(action, inset = false) // the line's own edge is inset already
            }
        }

        else -> {
            Row(
                edge.heightIn(min = DemoSize.button),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(DemoSpacing.block),
            ) {
                line(Modifier.weight(1f))
                QuietButton(
                    action.label,
                    action.onClick,
                    Modifier.padding(end = DemoSpacing.item),
                    align = QuietButtonAlign.End,
                )
            }
        }
    }
}

/** The one way a message is closed (docs/design/design-system.md, rule 25): a small ✕ whose drawing ends on the edge. */
@Composable
fun CloseAction(onClose: () -> Unit, modifier: Modifier = Modifier) {
    IconAction(DemoIcons.Close, stringResource(R.string.ds_dismiss), onClose, modifier, style = IconActionStyle.Quiet)
}

/**
 * A short state on a row or a card ("On this phone", "Default", "Recommended"): [DemoType.labelSmall] in the accent on
 * the soft accent, one line that ellipsises. Tonal, never a solid accent fill: the solid fill is the primary action's.
 */
@Composable
internal fun StatusPill(text: String, modifier: Modifier = Modifier) {
    val colors = LocalDemoColors.current
    Text(
        text,
        modifier
            .background(colors.accentSoft, CircleShape)
            .heightIn(min = DemoSize.tag)
            .padding(horizontal = DemoSpacing.block)
            .wrapContentHeight(Alignment.CenterVertically),
        color = colors.accent,
        style = DemoType.labelSmall,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
    )
}
