package com.suhel.llamabro.demo.designsystem.patterns.models

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import com.suhel.llamabro.demo.designsystem.components.DemoCard
import com.suhel.llamabro.demo.designsystem.components.DownloadRing
import com.suhel.llamabro.demo.designsystem.foundation.DemoSpacing
import com.suhel.llamabro.demo.designsystem.foundation.DemoType
import com.suhel.llamabro.demo.designsystem.foundation.LocalDemoColors
import com.suhel.llamabro.demo.designsystem.layout.Inline
import com.suhel.llamabro.demo.designsystem.layout.Stack

/**
 * The downloads under way, on the Models page only (docs/design/design-system.md, rule 30): each one's name over its
 * [stageLine], beside its ring, then how many [more] there are. It has no controls: all of it opens Downloads, where
 * they are.
 */
@Composable
fun DownloadsCard(
    downloads: List<Pair<String, DownloadView>>,
    more: String?,
    onOpen: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = LocalDemoColors.current
    DemoCard(modifier.fillMaxWidth(), onClick = onOpen) {
        Stack(DemoSpacing.block) {
            for ((name, view) in downloads) {
                Inline(DemoSpacing.block) {
                    DownloadRing(view.fraction, frozen = view.stage != DownloadStage.Downloading)
                    Stack(DemoSpacing.none) {
                        Text(name, color = colors.ink, style = DemoType.bodyMedium)
                        Text(stageLine(view), color = colors.muted, style = DemoType.bodySmall)
                    }
                }
            }
            if (more != null) Text(more, color = colors.muted, style = DemoType.bodySmall)
        }
    }
}
