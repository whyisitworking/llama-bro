package com.suhel.llamabro.demo.ui.library

import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.suhel.llamabro.demo.designsystem.patterns.models.DownloadStage
import com.suhel.llamabro.demo.designsystem.patterns.models.DownloadView
import com.suhel.llamabro.demo.library.EmbedderFit
import com.suhel.llamabro.demo.library.LibraryActivity
import com.suhel.llamabro.demo.library.LibraryWork
import com.suhel.llamabro.demo.library.Mismatch
import com.suhel.llamabro.demo.library.QueuedFile
import com.suhel.llamabro.demo.models.Format
import com.suhel.llamabro.demo.ui.keepAlive
import com.suhel.llamabro.demo.ui.shutDown
import com.suhel.llamabro.rag.DocumentInfo
import com.suhel.llamabro.rag.Hit
import com.suhel.llamabro.rag.IngestProgress
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Before
import org.junit.runner.RunWith

/** What the Library view model's tests share: fake controls over a test dispatcher, and the helpers that read a page. */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(AndroidJUnit4::class)
abstract class LibraryViewModelFixture {
    val main = UnconfinedTestDispatcher()
    val background = CoroutineScope(SupervisorJob() + main)
    val viewModels = mutableListOf<ViewModel>()

    @Before fun setUp() = Dispatchers.setMain(main)

    @After fun tearDown() {
        background.cancel()
        shutDown(main, viewModels)
    }

    class FakeEmbedder : EmbedderControl {
        override val download = MutableStateFlow<EmbedderDownload>(EmbedderDownload.OnPhone)

        // as the real one asks: each ask is an emission, the first when the page starts collecting, never a null while
        // the embedder is on the phone
        override val fit = MutableSharedFlow<EmbedderFit?>(replay = 1).also { it.tryEmit(EmbedderFit.Fits) }
        override val replying = MutableStateFlow(false)
        override val chatModel = MutableStateFlow<String?>(null)
        override val inUse = MutableStateFlow(false)

        // what the fit says when it is asked again: the memory as it is now
        var memory: EmbedderFit? = EmbedderFit.Fits
        var gets = 0
        var pauses = 0
        var stopped = true
        var removed = true
        var unloads = 0

        fun ask(answer: EmbedderFit?) {
            fit.tryEmit(answer)
        }

        // a load refused for room only asks the fit again, as the host does: the answer is what the memory is now
        fun refused() {
            ask(memory)
        }

        override fun get() {
            gets++
        }

        override fun pause() {
            pauses++
        }

        override suspend fun stop() = stopped

        override suspend fun remove() = removed

        override suspend fun unloadChatModel() {
            unloads++
        }
    }

    class FakeLibrary : LibraryControl {
        companion object {
            const val MAX_SEARCHES = 10
            const val SEARCH_MILLIS = 50L
        }

        override val pages = MutableStateFlow<Map<String, Int>>(emptyMap())
        override val documents = MutableStateFlow<List<DocumentInfo>?>(emptyList())
        override val mismatch = MutableStateFlow<Mismatch?>(null)
        override val activity = MutableStateFlow(LibraryActivity())
        val imported = mutableListOf<Pair<Uri, String>>()
        val cancelled = mutableListOf<String>()
        val dismissed = mutableListOf<String>()
        val removed = mutableListOf<String>()
        var removeFails = false
        var nameFails = false
        var rebuilds = 0
        var rebuilding: suspend () -> Unit = {}
        val texts = mutableMapOf<String, String>()
        val limits = mutableListOf<Int?>()
        val searched = mutableListOf<String>()
        var hits: List<Hit> = emptyList()
        var searchFails: Exception? = null

        // what the host does around a search: a lease is taken while it runs and given back at its end
        var whileSearching: (Boolean) -> Unit = {}

        // set when a query is searched again and again: the search then waits for ever, so a test fails (after its
        // virtual time) instead of looping
        var runaway = false

        /** Searches that started, and that ran to their end (a search that is cancelled by a restart never ends). */
        var startedSearches = 0
        var finishedSearches = 0

        override suspend fun search(query: String): List<Hit> {
            searched += query
            startedSearches++
            if (searched.size > MAX_SEARCHES) {
                runaway = true
                awaitCancellation()
            }
            whileSearching(true)
            try {
                // a search takes time: the lease is held across it, as the host's is
                delay(SEARCH_MILLIS)
                finishedSearches++
                searchFails?.let { throw it }
                return hits
            } finally {
                whileSearching(false)
            }
        }

        override suspend fun documentText(id: String, limit: Int?): String? {
            limits += limit
            return texts[id]?.let { if (limit == null) it else it.take(limit) }
        }

        override suspend fun nameOf(uri: Uri): String {
            if (nameFails && uri.lastPathSegment == "broken.md") error("no name")
            return uri.lastPathSegment.orEmpty()
        }

        override fun import(uri: Uri, name: String) {
            imported += uri to name
        }

        override fun cancelImport(id: String) {
            cancelled += id
        }

        override fun dismissFailure(id: String) {
            dismissed += id
            activity.value = activity.value.copy(failures = activity.value.failures.filterNot { it.id == id })
        }

        override suspend fun remove(id: String) {
            removed += id
            if (removeFails) error("disk full")
            documents.value = documents.value.orEmpty().filter { it.id != id }
        }

        // as the repository does: the rebuild is the work under way until it ends
        override suspend fun rebuild() {
            rebuilds++
            activity.value = LibraryActivity(LibraryWork.Rebuild())
            try {
                rebuilding()
            } finally {
                activity.value = LibraryActivity()
            }
        }
    }

    val library = FakeLibrary()
    val embedder = FakeEmbedder()
    val notes = Uri.parse("content://files/notes.md")

    fun viewModel() =
        LibraryViewModel(library, embedder, EMBEDDER, EMBEDDER_BYTES, background, main).also(viewModels::add)

    fun LibraryViewModel.page(): LibraryPage = page.keepAlive(background).value ?: error("no page yet")

    /** The library is importing notes.md, at [step]. */
    fun importing(step: IngestProgress? = null, stop: LibraryWork.Import.Stop = LibraryWork.Import.Stop.Possible) {
        library.activity.value =
            LibraryActivity(LibraryWork.Import(QueuedFile(notes.toString(), "notes.md"), step, stop))
    }

    fun arriving(stage: DownloadStage, fraction: Float, detail: String) =
        EmbedderDownload.Arriving(DownloadView(stage, "Q8_0", fraction, detail))

    fun dotted(vararg parts: String) = Format.dotted(*parts)

    val onPhone = dotted("On this phone", "36\u00A0MB")
    val ready = EmbedderCard.Ready(EMBEDDER, onPhone, removable = true)

    protected companion object {
        const val EMBEDDER = "BGE Small"
        const val EMBEDDER_BYTES = 36_685_152L
    }
}
