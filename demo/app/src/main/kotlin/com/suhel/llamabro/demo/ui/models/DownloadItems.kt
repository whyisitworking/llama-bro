package com.suhel.llamabro.demo.ui.models

import androidx.compose.runtime.Immutable
import com.suhel.llamabro.demo.designsystem.patterns.models.DownloadStage
import com.suhel.llamabro.demo.designsystem.patterns.models.DownloadView
import com.suhel.llamabro.demo.models.DownloadStatus
import com.suhel.llamabro.demo.models.ModelLibrary
import com.suhel.llamabro.demo.models.isLibraryEmbedder
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map

/** A download not on the phone yet: its [entry], how its ring and words stand, and its bytes. */
@Immutable
data class DownloadItem(val entry: ModelEntry, val view: DownloadView, val done: Long, val total: Long?) {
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
                        DownloadViews.of(key, status, bytes, ahead)?.let { view ->
                            val total = DownloadViews.totalOf(status, bytes)
                            DownloadItem(entry, view, DownloadViews.arrivedOf(status), total)
                        }
                    }
                }
            }
        }.distinctUntilChanged()

/** The downloads in one glance, for the sidebar's note and the Models bar's icon. */
@Immutable
data class DownloadsGlance(val arriving: Int = 0, val fraction: Float? = null, val needsYou: Boolean = false) {
    /** A failure first: it is what needs the person. */
    val note: String
        get() =
            when {
                needsYou -> NEEDS_YOU
                arriving == 0 -> "Nothing arriving"
                fraction == null -> "$arriving arriving"
                else -> "$arriving arriving\u00A0· ${(fraction * PERCENT).toInt()}%"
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
            )
        }
    }
}

internal const val ARRIVING = "Arriving"
internal const val NEEDS_YOU = "Needs you"
