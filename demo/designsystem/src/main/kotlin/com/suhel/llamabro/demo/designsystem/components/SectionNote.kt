package com.suhel.llamabro.demo.designsystem.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import com.suhel.llamabro.demo.designsystem.foundation.DemoSize
import com.suhel.llamabro.demo.designsystem.foundation.DemoSpacing
import com.suhel.llamabro.demo.designsystem.foundation.DemoType
import com.suhel.llamabro.demo.designsystem.foundation.LocalDemoColors
import com.suhel.llamabro.demo.designsystem.layout.isLargeText

/**
 * A muted line under a section's cards ("Changing this reloads the model."): inset like [SectionLabel], so it starts on
 * the text of the cards above it, not on the edge of their surface. With an [action] ("Reset") the line is a touch
 * target tall and the action, a quiet underlined word, ends it; the words wrap before the action gives way; at large
 * font ([isLargeText]) it goes under them. A [problem] is what is wrong with the value over it, in the danger ink.
 */
@Composable
fun SectionNote(text: String, modifier: Modifier = Modifier, action: TextAction? = null, problem: Boolean = false) {
    val colors = LocalDemoColors.current
    val line = @Composable { textModifier: Modifier ->
        Text(text, textModifier, color = if (problem) colors.danger else colors.muted, style = DemoType.bodySmall)
    }
    if (action == null) {
        line(modifier.padding(start = DemoSpacing.item))
        return
    }
    if (isLargeText()) {
        Column(modifier.fillMaxWidth().padding(horizontal = DemoSpacing.item)) {
            line(Modifier)
            LinkUnder(action, inset = false) // the note's own edge is inset already
        }
        return
    }
    Row(
        modifier
            .fillMaxWidth()
            .padding(start = DemoSpacing.item, end = DemoSpacing.item)
            .heightIn(min = DemoSize.target),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(DemoSpacing.block),
    ) {
        line(Modifier.weight(1f))
        QuietButton(action.label, action.onClick, align = QuietButtonAlign.End)
    }
}
