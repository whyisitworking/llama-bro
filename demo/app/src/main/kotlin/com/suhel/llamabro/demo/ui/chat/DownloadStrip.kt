package com.suhel.llamabro.demo.ui.chat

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
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.testTag
import com.suhel.llamabro.demo.designsystem.components.DownloadRing
import com.suhel.llamabro.demo.designsystem.foundation.DemoSize
import com.suhel.llamabro.demo.designsystem.foundation.DemoSpacing
import com.suhel.llamabro.demo.designsystem.foundation.DemoType
import com.suhel.llamabro.demo.designsystem.foundation.LocalDemoColors

/** A download as its strip shows it: the ring's [fraction], the [words] beside it, and the [label] read aloud. */
data class StripDownload(val fraction: Float, val words: String?, val label: String) {
    companion object {
        /** The download in [header], null when there is none. One that isn't moving has its ring and no words. */
        fun of(header: ChatHeader): StripDownload? {
            val fraction = header.downloadFraction ?: return null
            val progress = header.downloadLabel ?: return StripDownload(fraction, null, "Arriving")
            return StripDownload(
                fraction,
                "Downloading · ${progress.substringBefore(" ·")}",
                "Downloading · $progress",
            )
        }
    }
}

/**
 * The model's download at a large font (D224), under the top bar, whose title has no room for it there: the ring and
 * the percentage. The whole strip is one button that opens the model switcher, as the title does.
 */
@Composable
fun DownloadStrip(download: StripDownload, onSwitcher: () -> Unit) {
    Row(
        Modifier
            .testTag("download_strip")
            .fillMaxWidth()
            .clickable(role = Role.Button, onClick = onSwitcher)
            .heightIn(min = DemoSize.target)
            .padding(horizontal = DemoSpacing.gutter, vertical = DemoSpacing.inline),
        horizontalArrangement = Arrangement.spacedBy(DemoSpacing.block),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        DownloadRing(download.fraction, label = download.label, size = DemoSize.rowRing)
        download.words?.let {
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
