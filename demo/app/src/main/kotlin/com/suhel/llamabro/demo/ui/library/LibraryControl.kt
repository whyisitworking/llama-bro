package com.suhel.llamabro.demo.ui.library

import android.net.Uri
import com.suhel.llamabro.demo.designsystem.patterns.models.DownloadView
import com.suhel.llamabro.demo.library.EmbedderFit
import com.suhel.llamabro.demo.library.LibraryActivity
import com.suhel.llamabro.demo.library.Mismatch
import com.suhel.llamabro.rag.DocumentInfo
import com.suhel.llamabro.rag.Hit
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow

/** Where the embedder's file stands: not on the phone, arriving (or waiting, paused, stopped), or there. */
sealed interface EmbedderDownload {
    data object Absent : EmbedderDownload

    /** A download the Models panel would draw: its stage, how much has arrived and the line it says. */
    data class Arriving(val view: DownloadView) : EmbedderDownload

    data object OnPhone : EmbedderDownload
}

/** The Library's embedder as the page reads and drives it: its download, whether it fits, and what frees room. */
interface EmbedderControl {
    val download: Flow<EmbedderDownload>

    /**
     * Whether the embedder fits beside the chat model, asked afresh whenever what decides it changes (the chat model
     * loaded or unloaded, the default model, the embedder itself loaded or let go) and whenever an import, a rebuild
     * or a search is refused for room; null while the embedder isn't on the phone. The newest ask's answer stands,
     * and an ask still running when a newer one starts is dropped.
     */
    val fit: Flow<EmbedderFit?>

    /**
     * The chat model in memory now, by the name a cause of "doesn't fit" gives it (null when none is): a cause that
     * names a chat model is true only while that same model is in memory.
     */
    val chatModel: Flow<String?>

    /** A reply is under way, so the chat model can't be unloaded now. */
    val replying: Flow<Boolean>

    /** Something holds the embedder in memory (an import, a rebuild, a search, a chat's turn): its file isn't to go. */
    val inUse: Flow<Boolean>

    /** Starts the embedder's download, or resumes it. */
    fun get()

    /** Pauses the download, which [get] resumes. */
    fun pause()

    /** Stops the download and deletes what arrived; false when its work couldn't be told to stop. */
    suspend fun stop(): Boolean

    /** Deletes the embedder from the phone; false when its download's work couldn't be told to stop. */
    suspend fun remove(): Boolean

    /** Frees the chat model in memory, unless a reply holds it. */
    suspend fun unloadChatModel()
}

/** The library as the Library page reads and drives it: the app's repository, a fake in the tests. */
interface LibraryControl {
    /** How many pages each PDF has, by its document's id. */
    val pages: Flow<Map<String, Int>>

    /** The documents; null before the folder is read. */
    val documents: Flow<List<DocumentInfo>?>
    val mismatch: Flow<Mismatch?>

    /** What the imports and the rebuild do, wherever they were started. */
    val activity: StateFlow<LibraryActivity>

    /** The file's own name, which is its row's title before the document exists. */
    suspend fun nameOf(uri: Uri): String

    /** Adds the file to the queue; [activity] says how it goes. */
    fun import(uri: Uri, name: String)

    /** Stops the import of the file with [id] (its URI), if it can still be stopped. */
    fun cancelImport(id: String)

    fun dismissFailure(id: String)

    suspend fun remove(id: String)

    /** Rebuilds the index, to its end; [activity] says how it goes. */
    suspend fun rebuild()

    /** The passages that best answer [query], as of the last commit. */
    suspend fun search(query: String): List<Hit>

    /** The text of document [id] as it was imported (its first [limit] characters when given); null if not kept. */
    suspend fun documentText(id: String, limit: Int? = null): String?
}
