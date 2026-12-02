package com.suhel.llamabro.demo

import android.net.Uri
import com.suhel.llamabro.demo.chat.ChatLibrary
import com.suhel.llamabro.demo.chat.DocumentIndexes
import com.suhel.llamabro.demo.data.db.MessageDocument
import com.suhel.llamabro.demo.library.EmbedderHost
import com.suhel.llamabro.demo.library.LibraryRepository
import com.suhel.llamabro.demo.library.LongDocuments
import com.suhel.llamabro.demo.library.TextImport
import com.suhel.llamabro.demo.models.Catalog
import com.suhel.llamabro.demo.models.DownloadStatus
import com.suhel.llamabro.demo.models.ModelRepository
import com.suhel.llamabro.demo.server.ServerKey
import com.suhel.llamabro.demo.server.ServerMode
import com.suhel.llamabro.demo.ui.library.EmbedderControl
import com.suhel.llamabro.demo.ui.library.EmbedderDownload
import com.suhel.llamabro.demo.ui.library.LibraryControl
import com.suhel.llamabro.demo.ui.models.DownloadViews
import com.suhel.llamabro.demo.ui.models.shown
import com.suhel.llamabro.demo.ui.server.ServerControl
import com.suhel.llamabro.hub.HfModel
import com.suhel.llamabro.rag.Library
import com.suhel.llamabro.server.PairingRequest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map

/** Server mode as the Server page drives it. */
internal class ServerModeControl(private val server: ServerMode, private val keys: ServerKey) : ServerControl {
    override val state = server.state
    override val served = server.served
    override val log = server.log
    override val key = keys.value

    override suspend fun start(model: HfModel, slots: Int) = server.start(model, slots)

    override suspend fun stop() = server.stop()

    override suspend fun renewKey() {
        server.renewKey()
    }

    override val pairing = server.pairing

    override fun answerPairing(request: PairingRequest, approved: Boolean) = server.answerPairing(request, approved)
}

/** The Library's embedder as the page drives it, with its download from the models' library. */
internal class EmbedderDownloadControl(private val models: ModelRepository, private val embedders: EmbedderHost) :
    EmbedderControl {
    private val key = Catalog.embedder.key
    private val onPhone = models.library.map { all -> all.any { it.key == key } }.distinctUntilChanged()

    // the Models panel's own words for every stage, so a paused or stopped download is never "Get"
    override val download =
        combine(onPhone, models.shown(key), models.downloading.map { key in it }) { onPhone, status, queued ->
            when {
                onPhone || status is DownloadStatus.Complete -> {
                    EmbedderDownload.OnPhone
                }

                status == DownloadStatus.Absent && !queued -> {
                    EmbedderDownload.Absent
                }

                else -> {
                    // a queued download that hasn't started is Absent with a place in the queue: Waiting
                    val view = checkNotNull(DownloadViews.of(key, status, recordBytes = null)) { "no view" }
                    EmbedderDownload.Arriving(view)
                }
            }
        }.distinctUntilChanged()

    override val inUse = embedders.inUse

    override fun get() = models.get(key)

    override fun pause() = models.pause(key)

    override suspend fun stop() = models.cancel(key).await()

    // refused while a use holds the embedder; otherwise it is let go and no use can hold it until the file is
    // gone, which is one operation of the host's (a lease taken between the two would map the deleted file)
    override suspend fun remove(): Boolean = embedders.removing { models.remove(key) } ?: false
}

/** The library as the Library page drives it. */
internal class RepositoryLibraryControl(private val library: LibraryRepository, private val importer: TextImport) :
    LibraryControl {
    override val pages = library.pages
    override val documents = library.documents
    override val mismatch = library.mismatch
    override val activity = library.activity

    override suspend fun nameOf(uri: Uri) = importer.nameOf(uri)

    override fun import(uri: Uri, name: String) = library.import(uri, name)

    override fun cancelImport(id: String) = library.cancelImport(id)

    override fun dismissFailure(id: String) = library.dismissFailure(id)

    override suspend fun remove(id: String) = library.remove(id)

    override suspend fun rebuild() = library.rebuild()

    override suspend fun search(query: String) = library.search(query)

    override suspend fun documentText(id: String, limit: Int?) = library.documentText(id, limit)
}

/** The library as a chat answers from it: "Use my library", its search, and a source's document. */
internal class RepositoryChatLibrary(private val library: LibraryRepository) : ChatLibrary {
    override val hasDocuments = library.documents.map { it.isNotEmpty() }.distinctUntilChanged()

    override suspend fun <T> use(block: suspend (Library) -> T): T = library.leased(block)

    override suspend fun documentText(documentId: String) = library.documentText(documentId)
}

/** A chat's long documents' indexes, as the chat's documents use them. */
internal class LongDocumentIndexes(private val documents: LongDocuments) : DocumentIndexes {
    override suspend fun hasEmbedder() = documents.hasEmbedder()

    override suspend fun <T> use(
        document: MessageDocument,
        text: suspend () -> String,
        block: suspend (Library) -> T,
    ): T = documents.use(document, text, block)
}
