package com.suhel.llamabro.demo.chat

import android.util.Log
import com.suhel.llamabro.Endpoint
import com.suhel.llamabro.Model
import com.suhel.llamabro.demo.data.DocumentStore
import com.suhel.llamabro.demo.data.StoredMessage
import com.suhel.llamabro.demo.data.db.MessageDocument
import com.suhel.llamabro.demo.runtime.DocumentLimits
import com.suhel.llamabro.demo.runtime.Limit
import com.suhel.llamabro.demo.text.Untranslated
import com.suhel.llamabro.rag.Hit
import com.suhel.llamabro.rag.Library
import com.suhel.llamabro.rag.search
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put

/** The indexes of documents too long to send whole, each a library of its own that holds that document alone. */
interface DocumentIndexes {
    /** Whether the embedder is on the phone. */
    suspend fun hasEmbedder(): Boolean

    /** Runs [block] on [document]'s index, made from [text] the first time; the embedder is held until it ends. */
    suspend fun <T> use(document: MessageDocument, text: suspend () -> String, block: suspend (Library) -> T): T
}

/** What a turn reads, or why it can't start. */
sealed interface Attached {
    /** The chat's [rows], with the documents that go whole, and the passages its searched ones gave. */
    class Ready(val rows: List<StoredMessage>, val hits: List<Hit>) : Attached

    class Refused(val limit: Limit) : Attached
}

/**
 * A chat's attached documents: whether each goes whole or is searched, its text, and the passages a question finds in
 * those that are searched.
 */
class ChatDocuments(private val store: DocumentStore, private val indexes: DocumentIndexes) {
    /** The text of [document], sent ([draft] false) or still in the bar. */
    suspend fun text(document: MessageDocument, draft: Boolean = false): String =
        withContext(Dispatchers.IO) {
            (if (draft) store.draftFile(document.file) else store.file(document.file)).readText()
        }

    /** Moves the draft's [document] to its message; false when the draft no longer has it. */
    suspend fun commit(document: MessageDocument): Boolean = store.commit(document.file)

    /** Undoes [commit]: the message wasn't stored. */
    suspend fun uncommit(document: MessageDocument) = store.uncommit(document.file)

    /**
     * How the [document] of a draft goes, in a chat with [rows], on [model]. It goes whole when its text is short and
     * [room], asked with that text, is enough. Otherwise it is searched, which needs the embedder. The turn decides
     * when it reads passages: the library's ([readsPassages]), or those of a document the chat searches already.
     */
    suspend fun choiceForDraft(
        document: MessageDocument,
        rows: List<StoredMessage>,
        model: Model,
        readsPassages: Boolean,
        room: suspend (text: String) -> Room,
    ): DocumentChoice {
        val text = text(document, draft = true)
        if (!isShort(model, text, model.loadReport.contextSize / 2)) return searched()
        if (readsPassages || rows.any { it.document?.whole == false }) return DocumentChoice.InTheTurn
        return when (val left = room(text)) {
            Room.Enough -> DocumentChoice.Made(whole = true)
            Room.TooLittle -> searched()
            is Room.Unknown -> DocumentChoice.Refused(left.limit)
        }
    }

    private suspend fun searched(): DocumentChoice =
        cantSearch()?.let(DocumentChoice::Refused) ?: DocumentChoice.Made(whole = false)

    /** Whether the sent [document]'s text is at most half of [model]'s context; null when it can't be read. */
    suspend fun isShort(document: MessageDocument, model: Model): Boolean? =
        orNull { isShort(model, text(document), model.loadReport.contextSize / 2) }

    /** Why no document can be searched now; null when one can. */
    suspend fun cantSearch(): Limit? = if (indexes.hasEmbedder()) null else DocumentLimits.needsEmbedder()

    /**
     * What [user]'s turn reads of [rows]' documents, its own as [whole] says (null: as it was decided). One that can't
     * be read or searched refuses the turn: nothing is answered without it. [searches] runs once the turn's own is to
     * be searched, before it is, so that a search that fails is tried again as a search.
     */
    suspend fun attached(
        rows: List<StoredMessage>,
        user: StoredMessage,
        whole: Boolean?,
        searches: suspend () -> Unit,
    ): Attached {
        if (whole == false) {
            cantSearch()?.let { return Attached.Refused(it) }
            searches()
        }
        val read =
            if (whole == null) {
                rows
            } else {
                rows.map { if (it.id == user.id) it.copy(document = it.document?.copy(whole = whole)) else it }
            }
        return read(read, user)
    }

    private suspend fun read(rows: List<StoredMessage>, user: StoredMessage): Attached =
        orNull {
            val before = rows.filter { it.position <= user.position }
            val refusal = if (before.any { it.document?.whole == false }) cantSearch() else null
            if (refusal == null) {
                Attached.Ready(withTexts(rows), search(before, user.text))
            } else {
                Attached.Refused(refusal)
            }
        } ?: Attached.Refused(DocumentLimits.notSearched())

    /** [block]'s answer; null when a document couldn't be read or searched, whatever failed. */
    private suspend fun <T : Any> orNull(block: suspend () -> T): T? =
        try {
            block()
        } catch (e: CancellationException) {
            throw e
        } catch (
            @Suppress("TooGenericExceptionCaught") e: Exception,
        ) {
            Log.w("ChatDocuments", "a document wasn't read: ${e.javaClass.simpleName}")
            null
        }

    /**
     * Whether the app ended while it searched a document that [asked]'s turn searches too. Nothing starts that by
     * itself again ([tryAgain]): short on memory, Android could end the app each time the chat opened.
     */
    suspend fun interrupted(rows: List<StoredMessage>, asked: StoredMessage): Boolean =
        store.interrupted(rows.filter { it.position <= asked.position }.searchable())

    /** The person asks for what was [interrupted] in [rows]. */
    suspend fun tryAgain(rows: List<StoredMessage>) = store.forgetInterrupted(rows.searchable())

    private fun List<StoredMessage>.searchable(): List<String> =
        mapNotNull { row -> row.document?.takeIf { it.whole != true }?.file }

    /** [rows] with the text of each document that goes whole, as [History] sends it. */
    suspend fun withTexts(rows: List<StoredMessage>): List<StoredMessage> = rows.map { withText(it) }

    /** As [withTexts], for one row. */
    suspend fun withText(row: StoredMessage): StoredMessage =
        row.document?.takeIf { it.whole == true }?.let { row.copy(documentText = text(it)) } ?: row

    /**
     * The passages of [rows]' searched documents that best answer [question], numbered from 1. They share [PASSAGES],
     * so several documents don't fill the context. Any failure is the caller's: nothing is answered without them.
     */
    suspend fun search(rows: List<StoredMessage>, question: String): List<Hit> {
        val documents = rows.mapNotNull { it.document }.filter { it.whole == false }
        val each = if (documents.isEmpty()) 0 else maxOf(FEWEST, PASSAGES / documents.size)
        return documents
            .flatMap { document ->
                // a document sent without words is asked about by its name
                val words = question.ifBlank { document.name.substringBeforeLast('.') }
                store.searching(document.file) {
                    indexes.use(document, { text(document) }) { it.search(words, limit = each) }
                }
            }.numbered()
    }

    /**
     * Whether [text] is at most [most] of [model]'s tokens. It is counted a slice at a time and no further than it must
     * be: an answer lists every token, and a whole 8 MB document's would not fit in the app's memory. A slice's edge
     * can split a token in two, which only counts the text a little long.
     */
    private suspend fun isShort(model: Model, text: String, most: Int): Boolean {
        var count = 0
        var start = 0
        while (start < text.length && count <= most) {
            var end = minOf(start + SLICE_CHARS, text.length)
            if (end < text.length && text[end - 1].isHighSurrogate()) end--
            val slice = buildJsonObject { put("content", text.substring(start, end)) }
            count += tokenize(model, slice)
            start = end
        }
        return count <= most
    }

    private suspend fun tokenize(model: Model, body: JsonObject): Int =
        Json
            .parseToJsonElement(model.rawRequest(Endpoint.Tokenize, body.toString()).toList().joinToString(""))
            .jsonObject
            .getValue("tokens")
            .jsonArray.size

    private companion object {
        const val SLICE_CHARS = 16_384
        const val PASSAGES = 6
        const val FEWEST = 2
    }
}

/** These passages as one list, numbered from 1 in its order: a citation's number then names one of them. */
internal fun List<Hit>.numbered(): List<Hit> = mapIndexed { index, hit -> hit.copy(rank = index + 1) }

/** [text] as a message carries it, after its words: upstream's format (`formatAttachmentText`, b12979). */
@Untranslated("the model reads it, in upstream's format")
internal fun attachment(document: MessageDocument, text: String): String =
    "\n\n--- ${if (document.pages == null) "File" else "PDF File"}: ${document.name} ---\n$text"
