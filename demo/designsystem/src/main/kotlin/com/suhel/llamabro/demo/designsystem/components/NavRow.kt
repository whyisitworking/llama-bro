package com.suhel.llamabro.demo.designsystem.components

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.text.style.TextOverflow
import com.suhel.llamabro.demo.designsystem.foundation.DemoShapes
import com.suhel.llamabro.demo.designsystem.foundation.DemoSize
import com.suhel.llamabro.demo.designsystem.foundation.DemoSpacing
import com.suhel.llamabro.demo.designsystem.foundation.DemoType
import com.suhel.llamabro.demo.designsystem.foundation.LocalDemoColors

/**
 * A place to go from a menu (the sidebar's Models and Settings, D126): a muted [icon], the [title], and at the end a
 * soft [note] ("3 on this phone"). One touch target tall, rounded like a card where it presses. A screen reader hears
 * one button, "[title], [note]" ("Models, 3 on this phone"), or the title alone while there is no note; the visible
 * words are not read twice.
 */
@Composable
fun NavRow(
    icon: ImageVector,
    title: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    note: String? = null,
) {
    val colors = LocalDemoColors.current
    val spoken = if (note == null) title else "$title, $note"
    // named apart from the semantics block's own `onClick`, which would shadow the parameter inside it
    val click = onClick
    Row(
        modifier
            .fillMaxWidth()
            .clip(DemoShapes.card)
            .clickable(role = Role.Button, onClick = click)
            .clearAndSetSemantics {
                contentDescription = spoken
                role = Role.Button
                onClick {
                    click()
                    true
                }
            }.heightIn(min = DemoSize.target)
            .padding(horizontal = DemoSpacing.compact),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(DemoSpacing.item),
    ) {
        Icon(icon, contentDescription = null, tint = colors.muted, modifier = Modifier.size(DemoSize.icon))
        Text(
            title,
            Modifier.weight(1f),
            color = colors.ink,
            style = DemoType.rowLine,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        if (note != null) Text(note, color = colors.soft, style = DemoType.quietLabel, maxLines = 1)
    }
}
