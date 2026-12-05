package com.suhel.llamabro.demo.ui.models

import androidx.compose.runtime.Composable
import com.suhel.llamabro.demo.R
import com.suhel.llamabro.demo.designsystem.components.RowQuestion
import com.suhel.llamabro.demo.designsystem.components.TextAction
import com.suhel.llamabro.demo.models.DownloadStatus
import com.suhel.llamabro.demo.models.ModelLibrary
import com.suhel.llamabro.demo.models.Names
import com.suhel.llamabro.demo.text.UiText
import com.suhel.llamabro.demo.text.resolve
import com.suhel.llamabro.demo.text.uiText
import com.suhel.llamabro.hub.HfModel
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/**
 * What a download's ✕ asks (docs/design/design-system.md, rules 18 and 23), with every word of it: past 300 MB arrived,
 * whether to cancel it, or, of one that [stopped], whether to remove it. [row] is the row that asks, by its
 * [ModelEntry.listKey]: a search result's is its repository's, not the file's.
 */
data class CancelQuestion(val key: HfModel, val detail: UiText, val stopped: Boolean, val row: String? = null) {
    val title: UiText
        get() = uiText(if (stopped) R.string.models_remove_download_title else R.string.models_cancel_download_title)
    val confirmLabel: UiText
        get() = uiText(if (stopped) R.string.common_remove else R.string.models_cancel_download)

    /** It as a row asks it, in the phone's language. */
    @Composable
    fun asked(onConfirm: () -> Unit, onKeep: () -> Unit) =
        RowQuestion(
            title.resolve(),
            TextAction(confirmLabel.resolve(), onConfirm),
            onKeep,
            detail.resolve(),
        )
}

/**
 * The Models page's rows' download controls (docs/design/models-page.md §3): the ring pauses a download, resumes a
 * paused one and tries a stopped one again; the ✕ cancels, asking first as the card does ([DownloadViews.question]).
 * A row acts on the download of its own file, else the one its repo has under way ([downloading]); a cancel that
 * couldn't stop the work is said through [onProblem]. With [ownFileOnly] (Downloads, where every row is a file) a row
 * acts only on its own file's download, so one whose download has just ended never reaches another size's.
 */
class RowDownloads(
    private val models: ModelLibrary,
    private val scope: CoroutineScope,
    private val downloading: () -> List<HfModel>,
    private val ownFileOnly: Boolean = false,
    private val onProblem: (Problem) -> Unit,
) {
    // user input: the ✕ question asked, answered by Keep or Cancel download
    private val questionInput = MutableStateFlow<CancelQuestion?>(null)

    /** The question a ✕ asks, in its row; null while none is asked, and once its download has ended. */
    val question: StateFlow<CancelQuestion?> = questionInput.asStateFlow()

    fun toggle(entry: ModelEntry) {
        val key = downloadOf(entry) ?: return
        when (models.shownNow(key)) {
            is DownloadStatus.Downloading -> models.pause(key)
            is DownloadStatus.Partial, is DownloadStatus.Failed -> models.get(key)
            DownloadStatus.Absent, DownloadStatus.Complete -> Unit
        }
    }

    /** Cancels [entry]'s download, or asks first. */
    fun cancel(entry: ModelEntry) {
        val key = downloadOf(entry) ?: return
        val status = models.shownNow(key)
        // the row's own size is the record's total for its download (the one size, §7)
        val question =
            DownloadViews.question(
                key,
                status,
                entry.size?.bytes.takeIf { entry.key == key },
                stopped = status is DownloadStatus.Failed,
            )
        if (question == null) {
            cancel(key)
            return
        }
        val asked = question.copy(row = ModelEntry.listKey(entry))
        questionInput.value = asked
        // it is asked in a row, which outlives its download: one that has ended must not be asked about, nor the next
        // download of the same file
        scope.launch {
            models.state(key).first { it == DownloadStatus.Complete || it == DownloadStatus.Absent }
            questionInput.compareAndSet(asked, null)
        }
    }

    fun confirm() {
        val asked = questionInput.value ?: return
        questionInput.value = null
        // it may have landed as it was answered, before the question went: cancelling would delete the model
        when (models.state(asked.key).value) {
            is DownloadStatus.Downloading, is DownloadStatus.Partial, is DownloadStatus.Failed -> cancel(asked.key)
            DownloadStatus.Absent, DownloadStatus.Complete -> Unit
        }
    }

    fun keep() {
        questionInput.value = null
    }

    fun cancel(key: HfModel) {
        val cancelled = models.cancel(key)
        scope.launch {
            if (!cancelled.await()) {
                onProblem(
                    Problem(
                        uiText(R.string.models_could_not_cancel, Names.of(key)),
                        uiText(R.string.common_try_again_sentence),
                    ),
                )
            }
        }
    }

    private fun downloadOf(entry: ModelEntry): HfModel? {
        val now = downloading()
        val own = entry.key?.takeIf { it in now }
        if (ownFileOnly) return own
        return own ?: now.firstOrNull { it.repo.equals(entry.repo, ignoreCase = true) }
    }
}
