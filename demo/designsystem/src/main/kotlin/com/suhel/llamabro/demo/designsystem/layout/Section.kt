package com.suhel.llamabro.demo.designsystem.layout

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import com.suhel.llamabro.demo.designsystem.components.LocalOnSheet
import com.suhel.llamabro.demo.designsystem.components.SectionLabel

/**
 * A labelled section: the upper-case [label] (with an optional [action] at its end), [Gap.Inline] above its content,
 * and the content's parts [gap] apart. The label belongs to what follows it, so it sits closer to its own content than
 * to the section above: put sections in a [Stack] or a [Screen] with [Gap.Section] between them. The label starts where
 * the text inside the cards and rows starts ([SectionLabel]); on a sheet it is [Gap.Block] above its content.
 */
@Composable
fun Section(
    label: String,
    modifier: Modifier = Modifier,
    action: String? = null,
    onAction: (() -> Unit)? = null,
    gap: Gap = Gap.Block,
    content: @Composable ColumnScope.() -> Unit,
) {
    val labelGap = if (LocalOnSheet.current) Gap.Block else Gap.Inline
    Column(modifier.fillMaxWidth(), Arrangement.spacedBy(labelGap.size)) {
        SectionLabel(label, action = action, onAction = onAction)
        Column(Modifier.fillMaxWidth(), Arrangement.spacedBy(gap.size), content = content)
    }
}
