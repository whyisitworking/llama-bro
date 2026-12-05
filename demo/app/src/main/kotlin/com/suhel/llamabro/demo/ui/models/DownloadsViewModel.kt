package com.suhel.llamabro.demo.ui.models

import android.util.Log
import androidx.compose.runtime.Immutable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.suhel.llamabro.demo.R
import com.suhel.llamabro.demo.designsystem.patterns.models.DownloadStage
import com.suhel.llamabro.demo.models.ModelLibrary
import com.suhel.llamabro.demo.models.Names
import com.suhel.llamabro.demo.models.withoutEmbedder
import com.suhel.llamabro.demo.text.uiText
import com.suhel.llamabro.hub.HfModel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import java.io.IOException
import kotlin.coroutines.CoroutineContext

/** A model whose download finished since the page was last opened; [chats] when a chat can use it. */
@Immutable
data class ArrivedModel(val key: HfModel, val name: String, val chats: Boolean)

/** What the Downloads page shows. */
@Immutable
data class DownloadsPage(
    val arriving: List<DownloadItem> = emptyList(),
    val needsYou: List<DownloadItem> = emptyList(),
    val arrived: List<ArrivedModel> = emptyList(),
    val storage: StorageInfo? = null,
) {
    val isEmpty: Boolean get() = arriving.isEmpty() && needsYou.isEmpty() && arrived.isEmpty()
}

/**
 * The Downloads page: what is arriving, what needs the person, and what [arrived] since the page was last opened. Those
 * are [seen] as soon as they are shown, and stay on the page until it is left.
 */
class DownloadsViewModel(
    private val models: ModelLibrary,
    arrived: Flow<Set<String>>,
    private val seen: suspend (Set<String>) -> Unit,
    online: Flow<Boolean>,
    /** Where the page is built: [freeBytes] reads the disk. */
    io: CoroutineContext,
    private val freeBytes: () -> Long,
) : ViewModel() {
    // what the page has shown since it was opened: its own, as the settings forget each one once it is seen
    private val shown = MutableStateFlow<Set<String>>(emptySet())

    // collected only while the page is on screen: one that lands under another page isn't seen yet
    private val arrivals =
        arrived.onEach { keys ->
            if (keys.isNotEmpty()) {
                shown.update { it + keys }
                markSeen(keys)
            }
        }

    private val items = models.downloadItems()

    /** Null until the downloads and the models on the phone are read. */
    val page: StateFlow<DownloadsPage?> =
        combine(items, models.library, shown, online, arrivals) { items, library, keys, isOnline, _ ->
            val (needsYou, arriving) = items.partition { it.needsYou }
            val onPhone = library.withoutEmbedder()
            DownloadsPage(
                if (isOnline) arriving else arriving.map(::offline),
                needsYou,
                onPhone.filter { it.key.toString() in keys }.map { ArrivedModel(it.key, Names.of(it.key), it.chats) },
                StorageInfo(onPhone.sumOf { it.totalBytes }, freeBytes()),
            )
        }.flowOn(io)
            // no grace after the page is left ([WhileOnScreen] has one): a model that lands under another page is
            // marked seen only by the page that shows it
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(), null)

    // user input: a cancel that didn't happen, until its line is closed
    // a write the settings refuse leaves them unseen: shown now, and again the next time
    private suspend fun markSeen(keys: Set<String>) {
        try {
            seen(keys)
        } catch (e: IOException) {
            Log.w("Downloads", "arrivals not marked seen: ${e.javaClass.simpleName}")
        }
    }

    private val _problem = MutableStateFlow<Problem?>(null)
    val problem: StateFlow<Problem?> = _problem.asStateFlow()

    /** Cancel and its question, as a model's row has them. */
    val downloads =
        RowDownloads(models, viewModelScope, { current().mapNotNull { it.entry.key } }, ownFileOnly = true) {
            _problem.value = it
        }

    private fun current() = page.value?.let { it.arriving + it.needsYou }.orEmpty()

    fun dismissProblem() {
        _problem.value = null
    }

    /**
     * The ring's control on [item], by what it shows: one that will be tried again by itself offers Pause, though the
     * last try failed.
     */
    fun toggle(item: DownloadItem) {
        val key = item.entry.key ?: return
        when (item.view.stage) {
            DownloadStage.Downloading -> models.pause(key)
            DownloadStage.Paused, DownloadStage.Stopped -> models.get(key)
            DownloadStage.Waiting -> Unit
        }
    }

    /** The ✕ on [item]. */
    fun cancel(item: DownloadItem) = downloads.cancel(item.entry)

    private fun offline(item: DownloadItem): DownloadItem =
        when (item.view.stage) {
            DownloadStage.Downloading, DownloadStage.Waiting -> item.copy(view = item.view.copy(detail = OFFLINE))
            else -> item
        }

    private companion object {
        val OFFLINE = uiText(R.string.models_waiting_for_connection)
    }
}
