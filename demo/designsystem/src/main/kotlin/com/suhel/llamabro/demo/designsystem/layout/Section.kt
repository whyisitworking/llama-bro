package com.suhel.llamabro.demo.designsystem.layout

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Dp
import com.suhel.llamabro.demo.designsystem.components.LocalOnSheet
import com.suhel.llamabro.demo.designsystem.components.SectionLabel
import com.suhel.llamabro.demo.designsystem.components.TextAction
import com.suhel.llamabro.demo.designsystem.foundation.DemoSpacing

/**
 * A labelled section: the upper-case [label] (with an optional [action] at its end), [DemoSpacing.inline] above its
 * content, and the content's parts [gap] apart. The label belongs to what follows it, so it sits closer to its own
 * content than to the section above: put sections in a [Stack] or a [Screen] with [DemoSpacing.section] between them.
 * The label starts where the text inside the cards and rows starts ([SectionLabel]); on a sheet it is
 * [DemoSpacing.block] above its content.
 */
@Composable
fun Section(
    label: String,
    modifier: Modifier = Modifier,
    action: TextAction? = null,
    gap: Dp = DemoSpacing.block,
    content: @Composable ColumnScope.() -> Unit,
) {
    val labelGap = if (LocalOnSheet.current) DemoSpacing.block else DemoSpacing.inline
    Column(modifier.fillMaxWidth(), Arrangement.spacedBy(labelGap)) {
        SectionLabel(label, action = action)
        Column(Modifier.fillMaxWidth(), Arrangement.spacedBy(gap), content = content)
    }
}
