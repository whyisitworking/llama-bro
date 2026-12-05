package com.suhel.llamabro.demo.ui.models

import androidx.compose.runtime.Immutable
import com.suhel.llamabro.demo.R
import com.suhel.llamabro.demo.designsystem.patterns.models.DownloadStage
import com.suhel.llamabro.demo.models.DownloadStatus
import com.suhel.llamabro.demo.models.ModelLibrary
import com.suhel.llamabro.demo.models.isLibraryEmbedder
import com.suhel.llamabro.demo.text.UiText
import com.suhel.llamabro.demo.text.uiPlural
import com.suhel.llamabro.demo.text.uiText
import com.suhel.llamabro.hub.HfModel
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map

/** A download not on the phone yet: its [entry], how its ring and words stand, and its bytes. */
@Immutable
data class DownloadItem(val entry: ModelEntry, val view: DownloadLine, val done: Long, val total: Long?) {
    /** It stopped, and goes on only when the person acts. */
    val needsYou: Boolean get() = view.stage == DownloadStage.Stopped
}

/** Every download but the Library's embedder's, in their order: the one source of all that says how they go. */
@OptIn(ExperimentalCoroutinesApi::class)
internal fun ModelLibrary.downloadItems(): Flow<List<DownloadItem>> =
    downloading
        .map { keys -> keys.filterNot { isLibraryEmbedder(it.repo) } }
        .distinctUntilChanged()
        .flatMapLatest { keys ->
            if (keys.isEmpty()) {
                flowOf(emptyList())
            } else {
                combine(combine(keys.map(::state)) { it.toList() }, records, running) { states, records, running ->
                    keys.zip(states).mapNotNull { (key, status) ->
                        val entry = ModelEntry.downloading(key, records[key])
                        val ahead = running?.takeIf { it != key }?.let { ModelEntry.downloading(it, records[it]).name }
                        val bytes = entry.size?.bytes
                        DownloadViews.of(key, status.unlessRetried(key == running), bytes, ahead)?.let { view ->
                            val total = DownloadViews.totalOf(status, bytes)
                            DownloadItem(entry, view, DownloadViews.arrivedOf(status), total)
                        }
                    }
                }
            }
        }.distinctUntilChanged()

/**
 * Where [model]'s download stands for the person, on every screen that says so or acts on it: its state, but for one
 * the worker tries again by itself, which goes on arriving ([unlessRetried]).
 */
internal fun ModelLibrary.shown(model: HfModel): Flow<DownloadStatus> =
    combine(state(model), running) { status, running -> status.unlessRetried(model == running) }.distinctUntilChanged()

/** [shown] as it is now. */
internal fun ModelLibrary.shownNow(model: HfModel): DownloadStatus =
    state(model).value.unlessRetried(model == running.value)

/**
 * This state, but for a download the worker still has ([running]) that fell out of it with something the worker tries
 * again by itself (a dropped connection, work the system stopped): it goes on arriving, with nothing for the person to
 * do, and its bytes as they were.
 */
private fun DownloadStatus.unlessRetried(running: Boolean): DownloadStatus =
    when {
        !running -> this
        this is DownloadStatus.Failed && failure.retryable -> resting(bytesDone, bytesTotal)
        this is DownloadStatus.Partial -> resting(bytesDone, bytesTotal)
        else -> this
    }

// no speed and no time left until it moves again
private fun resting(done: Long, total: Long) = DownloadStatus.Downloading(done, total, null, null)

/** The downloads in one glance, for the sidebar's note and the Models bar's icon. */
@Immutable
data class DownloadsGlance(
    val arriving: Int = 0,
    val fraction: Float? = null,
    val needsYou: Boolean = false,
    /** One of them is downloading now; the rest wait or are paused. */
    val moving: Boolean = false,
) {
    /** A failure first: it is what needs the person. */
    val note: UiText
        get() =
            when {
                needsYou -> NEEDS_YOU
                arriving == 0 -> uiText(R.string.models_nothing_arriving)
                fraction == null -> uiPlural(R.plurals.models_arriving, arriving)
                else -> uiPlural(R.plurals.models_arriving_share, arriving, arriving, (fraction * PERCENT).toInt())
            }

    internal companion object {
        private const val PERCENT = 100

        /** [items] at a glance; their share is known once every size is. */
        fun of(items: List<DownloadItem>): DownloadsGlance {
            val arriving = items.filterNot { it.needsYou }
            val totals = arriving.mapNotNull { it.total }
            val known = arriving.isNotEmpty() && totals.size == arriving.size
            return DownloadsGlance(
                arriving.size,
                if (known) (arriving.sumOf { it.done }.toFloat() / totals.sum()).coerceIn(0f, 1f) else null,
                items.any { it.needsYou },
                items.any { it.view.stage == DownloadStage.Downloading },
            )
        }
    }
}

internal val NEEDS_YOU = uiText(R.string.models_needs_you)
