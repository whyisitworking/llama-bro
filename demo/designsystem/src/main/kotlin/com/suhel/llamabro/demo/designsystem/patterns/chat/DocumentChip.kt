package com.suhel.llamabro.demo.designsystem.patterns.chat

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import com.suhel.llamabro.demo.designsystem.R
import com.suhel.llamabro.demo.designsystem.components.DemoIcons
import com.suhel.llamabro.demo.designsystem.foundation.DemoShapes
import com.suhel.llamabro.demo.designsystem.foundation.DemoSize
import com.suhel.llamabro.demo.designsystem.foundation.DemoSpacing
import com.suhel.llamabro.demo.designsystem.foundation.DemoType
import com.suhel.llamabro.demo.designsystem.foundation.LocalDemoColors
import com.suhel.llamabro.demo.designsystem.layout.isLargeText

/** A document as its chip says it: its [name], and a [detail] ("12 pages", "Reading page 3 of 12"). */
@Immutable
data class DocumentLabel(val name: String, val detail: String? = null)

/**
 * A document attached to a message: its glyph, its name and its detail, "Lease agreement.pdf · 12 pages". A long name
 * is cut in its middle, so its type and the whole detail always show; at a large font the detail goes under the name.
 * With an [onRemove] (in the message bar) it ends with
 * a ✕ of its own, a 48 dp target named for the document; on a sent message it has none.
 */
@Composable
fun DocumentChip(document: DocumentLabel, modifier: Modifier = Modifier, onRemove: (() -> Unit)? = null) {
    val colors = LocalDemoColors.current
    Row(
        modifier
            .widthIn(
                max = DemoSize.documentChipWidth,
            ).heightIn(min = DemoSize.target)
            .clip(DemoShapes.card)
            .background(colors.bubble),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(
            Modifier
                .weight(1f, fill = false)
                .padding(start = DemoSpacing.item, end = if (onRemove == null) DemoSpacing.item else DemoSpacing.none)
                .semantics(mergeDescendants = true) {},
            horizontalArrangement = Arrangement.spacedBy(DemoSpacing.block),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(DemoIcons.Document, null, Modifier.size(DemoSize.iconSmall), tint = colors.muted)
            if (isLargeText()) {
                Column(Modifier.weight(1f, fill = false)) {
                    Name(document.name)
                    document.detail?.let { Detail(it) }
                }
            } else {
                Row(Modifier.weight(1f, fill = false)) {
                    Name(document.name, Modifier.weight(1f, fill = false))
                    document.detail?.let { Detail(" · $it") }
                }
            }
        }
        if (onRemove != null) {
            Box(
                Modifier.size(DemoSize.target).clickable(role = Role.Button, onClick = onRemove),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    DemoIcons.Close,
                    stringResource(R.string.ds_remove_document, document.name),
                    Modifier.size(DemoSize.iconSmall),
                    tint = colors.muted,
                )
            }
        }
    }
}

@Composable
private fun Name(name: String, modifier: Modifier = Modifier) =
    Text(
        name,
        modifier,
        color = LocalDemoColors.current.ink,
        style = DemoType.bodyMedium,
        maxLines = 1,
        overflow = TextOverflow.MiddleEllipsis,
    )

@Composable
private fun Detail(detail: String) = Text(detail, color = LocalDemoColors.current.muted, style = DemoType.bodyMedium)
