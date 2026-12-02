package com.suhel.llamabro.demo.library

import com.suhel.llamabro.Model
import com.suhel.llamabro.demo.data.DocumentStore
import com.suhel.llamabro.demo.data.db.MessageDocument
import com.suhel.llamabro.hub.HfModel
import com.suhel.llamabro.rag.Chunker
import com.suhel.llamabro.rag.Document
import com.suhel.llamabro.rag.EmbeddingFormat
import com.suhel.llamabro.rag.IndexMismatch
import com.suhel.llamabro.rag.Library
import com.suhel.llamabro.rag.TokenCounter
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.withContext
import okio.FileSystem
import okio.Path.Companion.toOkioPath

/**
 * The indexes of the chats' long documents, each in its own folder in [store] and never in the person's library. An
 * index is open only while it is used: nothing of it is in memory between questions, and nothing can write to its
 * folder once the turn that used it has ended, so deleting its message leaves nothing behind.
 */
class LongDocuments(
    private val fs: FileSystem,
    private val store: DocumentStore,
    private val embedders: EmbedderHost,
    private val embedder: HfModel,
    private val onPhone: suspend () -> Boolean,
    private val chunker: (Model) -> Chunker = { Chunker(counter = TokenCounter.Model(it)) },
) {
    /** Whether the embedder is on the phone. */
    suspend fun hasEmbedder(): Boolean = onPhone()

    /**
     * Runs [block] on [document]'s index, made from [text] the first time; the embedder is held until it ends. One use
     * of a document's index at a time, and never during its deletion ([DocumentStore.holdingIndex]).
     */
    suspend fun <T> use(document: MessageDocument, text: suspend () -> String, block: suspend (Library) -> T): T =
        store.holdingIndex(document.file) { useHeld(document, text, block) }

    private suspend fun <T> useHeld(
        document: MessageDocument,
        text: suspend () -> String,
        block: suspend (Library) -> T,
    ): T =
        embedders.use(embedder) { model ->
            val library = open(document, model)
            try {
                // committed once, whole: an index stopped while it was made is empty, and is made again
                if (library.documents().isEmpty()) {
                    val title = document.name.substringBeforeLast('.').ifBlank { document.name }
                    library.add(Document(document.file, title, text(), document.name)).collect()
                }
                block(library)
            } finally {
                withContext(NonCancellable) { library.closeAndJoin() }
            }
        }

    private suspend fun open(document: MessageDocument, model: Model): Library {
        val dir = store.index(document.file).toOkioPath()
        val format = EmbeddingFormat.of(model.info)
        return try {
            Library.open(fs, dir, model, format, chunker(model))
        } catch (_: IndexMismatch) {
            // made by another embedder: it holds nothing but this document, whose text makes it again
            fs.deleteRecursively(dir)
            Library.open(fs, dir, model, format, chunker(model))
        }
    }
}
