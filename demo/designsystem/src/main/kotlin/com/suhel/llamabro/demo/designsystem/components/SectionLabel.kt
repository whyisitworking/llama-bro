package com.suhel.llamabro.demo.designsystem.components

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import com.suhel.llamabro.demo.designsystem.foundation.DemoSpacing
import com.suhel.llamabro.demo.designsystem.foundation.DemoType
import com.suhel.llamabro.demo.designsystem.foundation.LocalDemoColors
import com.suhel.llamabro.demo.designsystem.layout.isLargeText

/**
 * The one section heading ("Picked for your phone", "Today"), with an optional [action] at the end ("What's a
 * model?") or a [note] there instead ("6.1 GB · 120 GB free", what the section's models take): [DemoType.quietLabel],
 * Medium, in sentence case and the soft ink, with no tracking (D123, D217). It is inset by the
 * cards' and rows' own padding ([DemoSpacing.item]), on a screen and on a sheet alike, so it starts where the text of
 * the cards and rows under it starts, not on the edge of their surface.
 * At large font ([isLargeText]) the heading wraps and the action or the note moves under it, so the heading is never
 * the part that is cut. An action that can come and go with what is under it stays and turns off ([canAct]), so that
 * nothing moves.
 */
@Composable
fun SectionLabel(
    text: String,
    modifier: Modifier = Modifier,
    action: TextAction? = null,
    note: String? = null,
    canAct: Boolean = true,
) {
    val colors = LocalDemoColors.current
    val edge = modifier.fillMaxWidth().padding(start = DemoSpacing.item)
    if (isLargeText()) {
        Column(edge) {
            Text(text, color = colors.soft, style = DemoType.quietLabel)
            // the label's own edge is inset already
            if (action != null) LinkUnder(action, inset = false, enabled = canAct)
            if (note != null) Text(note, color = colors.soft, style = DemoType.bodySmall)
        }
        return
    }
    Row(edge, verticalAlignment = Alignment.CenterVertically) {
        Text(
            text,
            Modifier.weight(1f),
            color = colors.soft,
            style = DemoType.quietLabel,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        // with an action the row is the action's 48 dp, like Material's list subheader: a target that reaches past
        // its row is cut by the parent's bounds, and accessibility services see only what's left (F130)
        if (action != null) {
            QuietButton(
                text = action.label,
                onClick = action.onClick,
                modifier = Modifier.padding(end = DemoSpacing.item),
                enabled = canAct,
                align = QuietButtonAlign.End,
            )
        }
        // text items end where a text action's words end (D218)
        if (note != null) {
            Text(
                note,
                Modifier.padding(start = DemoSpacing.block, end = DemoSpacing.textEdge),
                color = colors.soft,
                style = DemoType.bodySmall,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}
