package com.suhel.llamabro.demo.models

import com.suhel.llamabro.demo.data.ModelSenses
import com.suhel.llamabro.hub.HfModel

/**
 * Whether [key] is a model a chat can talk to: not the Library's embedder (in any quant); else, once its [header] has
 * been read (D155), what it says: a GGUF with no chat template is an embedding or rerank model, which loads with
 * `ModelTask.Embedding` or `ModelTask.Rerank`; else, unread, not a model named for embedding or reranking. The one test
 * behind the chat's model switcher, the Models page and the Server page ([LibraryModel.chats]), so an embedder
 * downloaded for the Library is never offered as a chat model.
 */
fun isChatModel(key: HfModel, header: ModelSenses? = null): Boolean {
    if (isLibraryEmbedder(key.repo)) return false
    val repo = key.repo.lowercase()
    return header?.chats ?: NOT_CHAT.none { it in repo }
}

/**
 * Whether [repo] is the Library's embedder's, whatever the quant. Only the Library page shows it: the Models page and
 * the drawer's count leave it out, and every other embedding model is an ordinary model there.
 */
fun isLibraryEmbedder(repo: String): Boolean = repo.equals(Catalog.embedder.key.repo, ignoreCase = true)

/** The models the Models page lists and the drawer counts, in their order: all but the Library's embedder. */
fun List<LibraryModel>.withoutEmbedder(): List<LibraryModel> = filterNot { isLibraryEmbedder(it.key.repo) }

/** The chat models of a list, in its order ([LibraryModel.chats]). */
fun List<LibraryModel>.forChat(): List<LibraryModel> = filter { it.chats }

private val NOT_CHAT = listOf("embed", "rerank")
