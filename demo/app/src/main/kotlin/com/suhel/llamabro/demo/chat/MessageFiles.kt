package com.suhel.llamabro.demo.chat

import com.suhel.llamabro.demo.data.ChatRepository
import com.suhel.llamabro.demo.data.NewMessage
import kotlinx.coroutines.CancellationException

/** Moves a message's pictures and document out of the draft as it is stored. */
internal class MessageFiles(private val chats: ChatRepository, private val documents: ChatDocuments?) {
    /**
     * Runs [store] with [message]'s files moved to where its row names them. When it isn't stored, the draft gets back
     * what was moved here, and never a file that a message already sent holds. A picture or a document that is no
     * longer in the draft fails it, storing nothing: the row would name a file that is gone, or another message's.
     */
    suspend fun storing(message: NewMessage, store: suspend () -> Unit) {
        val document = message.document
        val pictures = checkNotNull(chats.commitDraftImages(message.images)) { "a picture of the message is gone" }
        var documentMoved = false
        try {
            if (document != null) {
                documentMoved = checkNotNull(documents).commit(document)
                check(documentMoved) { "the document of the message is gone" }
            }
            store()
        } catch (e: CancellationException) {
            throw e
        } catch (
            @Suppress("TooGenericExceptionCaught") e: Exception,
        ) {
            // whatever stopped the store, the draft gets its pictures and document back
            chats.returnDraftImages(pictures)
            if (document != null && documentMoved) documents?.uncommit(document)
            throw e
        }
    }
}
