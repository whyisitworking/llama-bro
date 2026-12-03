package com.suhel.llamabro.demo.ui.library

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.ui.Modifier
import com.suhel.llamabro.demo.designsystem.patterns.models.DownloadRow
import com.suhel.llamabro.demo.designsystem.patterns.models.DownloadStage
import com.suhel.llamabro.demo.designsystem.patterns.models.DownloadView
import com.suhel.llamabro.demo.models.Catalog
import com.suhel.llamabro.demo.ui.models.CancelQuestion
import com.suhel.llamabro.demo.ui.models.DownloadViews

/** What the embedder's arriving row does, wherever it is drawn: the Library, and the chat's line that started it. */
@Immutable
class EmbedderRowActions(
    val onGet: () -> Unit = {},
    val onPause: () -> Unit = {},
    /** Stops the download and deletes what arrived. */
    val onStop: () -> Unit = {},
    /** Asks (true) or stops asking (false) whether to remove a stopped download. */
    val onAsk: (Boolean) -> Unit = {},
)

/**
 * The embedder's download, as Downloads has every other (rule 23): its ring pauses, resumes or tries again, and its ✕
 * cancels it; one that stopped asks before it is removed, while [asking].
 */
@Composable
internal fun EmbedderArrivingRow(
    name: String,
    view: DownloadView,
    asking: Boolean,
    actions: EmbedderRowActions,
    modifier: Modifier = Modifier,
) {
    val stopped = view.stage == DownloadStage.Stopped
    val question =
        CancelQuestion(
            Catalog.embedder.key,
            DownloadViews.removing(name, arrived = view.fraction > 0f),
            stopped = true,
        ).asked(actions.onStop, onKeep = { actions.onAsk(false) })
    DownloadRow(
        name,
        view,
        onToggle = if (view.stage == DownloadStage.Downloading) actions.onPause else actions.onGet,
        onCancel = { if (stopped) actions.onAsk(true) else actions.onStop() },
        modifier = modifier,
        question = question.takeIf { asking && stopped },
    )
}
