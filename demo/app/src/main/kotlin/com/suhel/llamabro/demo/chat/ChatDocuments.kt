package com.suhel.llamabro.demo.chat

import android.util.Log
import com.suhel.llamabro.Endpoint
import com.suhel.llamabro.Model
import com.suhel.llamabro.chat.Content
import com.suhel.llamabro.chat.Message
import com.suhel.llamabro.demo.data.DocumentStore
import com.suhel.llamabro.demo.data.StoredMessage
import com.suhel.llamabro.demo.data.db.MessageDocument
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
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject

/** The indexes of documents too long to send whole, each a library of its own that holds that document alone. */
interface DocumentIndexes {
    /** Whether the embedder is on the phone. */
    suspend fun hasEmbedder(): Boolean

    /** Runs [block] on [document]'s index, made from [text] the first time; the embedder is held until it ends. */
    suspend fun <T> use(document: MessageDocument, text: suspend () -> String, block: suspend (Library) -> T): T
}

/** How a model gets a document, or why it can't yet. */
enum class DocumentFit { Whole, Searched, NeedsEmbedder }

/**
 * What a document is decided for: the loaded [model], the chat's [rows], its [system] prompt, and how long a [reply]
 * may be.
 */
class DocumentTurn(val model: Model, val rows: List<StoredMessage>, val system: String?, val reply: Int)

/** What a turn reads, or why it can't start. */
sealed interface Attached {
    /**
     * The chat's [rows], with the documents that go whole, and the passages its searched ones gave. [note] says that
     * this question's was just found to be one of those.
     */
    class Ready(val rows: List<StoredMessage>, val hits: List<Hit>, val note: Limit?) : Attached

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
     * Whether [on]'s model reads the document of [asked] whole, its text being [text]: when that takes at most half the
     * context, and the whole prompt, as the turn will send it, leaves room for the reply. Both are the model's own
     * counts, of the text alone; a picture or a recording is counted as [MEDIA_TOKENS].
     */
    suspend fun fit(on: DocumentTurn, asked: StoredMessage, text: String): DocumentFit {
        val context = on.model.loadReport.contextSize
        return when {
            isShort(on.model, text, context / 2) && hasRoom(on, asked.copy(documentText = text), context) -> {
                DocumentFit.Whole
            }

            !indexes.hasEmbedder() -> {
                DocumentFit.NeedsEmbedder
            }

            else -> {
                DocumentFit.Searched
            }
        }
    }

    private suspend fun hasRoom(on: DocumentTurn, asked: StoredMessage, context: Int): Boolean {
        val seen = withTexts(seenBefore(on.rows, asked))
        val prompt =
            listOfNotNull(on.system?.let(Message::system)) +
                History.prompt(seen, asked, hears = on.model.info.supportsAudio)
        return tokens(on.model, prompt) + minOf(on.reply, context / REPLY_SHARE) <= context
    }

    /**
     * What [user]'s turn reads. Its own document is decided first when it wasn't as it was sent, and [decided] then
     * stores that. A document that can't be read or searched refuses the turn: nothing is answered without it.
     */
    suspend fun attached(on: DocumentTurn, user: StoredMessage, decided: suspend (whole: Boolean) -> Unit): Attached =
        try {
            val document = user.document
            val fit = document?.takeIf { it.whole == null }?.let { fit(on, user, text(it)) }
            val refusal = fit?.let(DocumentLimits::of)
            if (refusal != null) {
                Attached.Refused(refusal)
            } else {
                val whole = fit?.let { it == DocumentFit.Whole }
                if (whole != null) decided(whole)
                val rows =
                    on.rows.map {
                        if (it.id == user.id &&
                            whole != null
                        ) {
                            it.copy(document = document.copy(whole = whole))
                        } else {
                            it
                        }
                    }
                Attached.Ready(
                    withTexts(rows),
                    search(rows.filter { it.position <= user.position }, user.text),
                    DocumentLimits.searched().takeIf { whole == false },
                )
            }
        } catch (e: CancellationException) {
            throw e
        } catch (
            @Suppress("TooGenericExceptionCaught") e: Exception,
        ) {
            Log.w("ChatDocuments", "a document wasn't read: ${e.javaClass.simpleName}")
            Attached.Refused(DocumentLimits.notSearched())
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
            count += ask(model, Endpoint.Tokenize, slice).getValue("tokens").jsonArray.size
            start = end
        }
        return count <= most
    }

    private suspend fun tokens(model: Model, prompt: List<Message>): Int {
        var media = 0
        val body =
            buildJsonObject {
                putJsonArray("messages") {
                    for (message in prompt) {
                        val (role, parts) = message.roleAndParts()
                        media += parts.count { it !is Content.Text }
                        add(
                            buildJsonObject {
                                put("role", role)
                                put("content", parts.filterIsInstance<Content.Text>().joinToString("") { it.text })
                            },
                        )
                    }
                }
                putJsonObject("chat_template_kwargs") { put("enable_thinking", false) }
            }
        return ask(model, Endpoint.CountTokens, body).getValue("input_tokens").jsonPrimitive.int + media * MEDIA_TOKENS
    }

    private suspend fun ask(model: Model, endpoint: Endpoint, body: JsonObject): JsonObject =
        Json.parseToJsonElement(model.rawRequest(endpoint, body.toString()).toList().joinToString("")).jsonObject

    private companion object {
        /** More than most pictures take, so one that takes less is never why a prompt doesn't fit. */
        const val MEDIA_TOKENS = 1_536

        /** The reply's room is at most this share of the context, or a small context would send nothing whole. */
        const val REPLY_SHARE = 4

        const val SLICE_CHARS = 16_384
        const val PASSAGES = 6
        const val FEWEST = 2
    }
}

private fun Message.roleAndParts(): Pair<String, List<Content>> =
    when (this) {
        is Message.System -> "system" to listOf(Content.Text(text))
        is Message.User -> "user" to content
        is Message.Assistant -> "assistant" to listOf(Content.Text(content.orEmpty()))
        is Message.ToolResult -> "user" to listOf(Content.Text(content))
        is Message.Compaction -> "user" to listOf(Content.Text(summary))
    }

/** These passages as one list, numbered from 1 in its order: a citation's number then names one of them. */
internal fun List<Hit>.numbered(): List<Hit> = mapIndexed { index, hit -> hit.copy(rank = index + 1) }

/** [text] as a message carries it, after its words: upstream's format (`formatAttachmentText`, b12653). */
internal fun attachment(document: MessageDocument, text: String): String =
    "\n\n--- ${if (document.pages == null) "File" else "PDF File"}: ${document.name} ---\n$text"
