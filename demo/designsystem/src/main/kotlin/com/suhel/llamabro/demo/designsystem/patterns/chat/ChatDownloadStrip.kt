package com.suhel.llamabro.demo.designsystem.patterns.chat

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.testTag
import com.suhel.llamabro.demo.designsystem.components.DownloadRing
import com.suhel.llamabro.demo.designsystem.foundation.DemoSize
import com.suhel.llamabro.demo.designsystem.foundation.DemoSpacing
import com.suhel.llamabro.demo.designsystem.foundation.DemoType
import com.suhel.llamabro.demo.designsystem.foundation.LocalDemoColors

/**
 * The model's download at a large font (D224), under the top bar, whose title has no room for it there: the ring at
 * [fraction] and the [words]. The ring says the whole of it aloud ([label]). The strip is one button ([onClick]).
 */
@Composable
fun ChatDownloadStrip(
    fraction: Float,
    words: String?,
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier
            .fillMaxWidth()
            .clickable(role = Role.Button, onClick = onClick)
            .heightIn(min = DemoSize.target)
            .padding(horizontal = DemoSpacing.gutter, vertical = DemoSpacing.inline),
        horizontalArrangement = Arrangement.spacedBy(DemoSpacing.block),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        DownloadRing(fraction, label = label, size = DemoSize.rowRing)
        words?.let {
            // the ring says it, with the time left
            Text(
                it,
                Modifier.clearAndSetSemantics { testTag = "download_words" },
                color = LocalDemoColors.current.muted,
                style = DemoType.bodyMedium,
            )
        }
    }
}
