package com.suhel.llamabro.demo.chat

import com.suhel.llamabro.ModelInfo
import com.suhel.llamabro.demo.data.ChatRepository
import com.suhel.llamabro.demo.data.MessageChange
import com.suhel.llamabro.demo.data.Source
import com.suhel.llamabro.demo.data.StoredMessage
import com.suhel.llamabro.rag.Hit
import com.suhel.llamabro.rag.Library
import com.suhel.llamabro.rag.SearchArgs
import com.suhel.llamabro.rag.asContext
import com.suhel.llamabro.rag.search
import com.suhel.llamabro.rag.searchTool
import com.suhel.llamabro.typed.TypedTool
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf

/** The person's library as a chat uses it (docs/design/rag.md). */
interface ChatLibrary {
    /** Whether the library holds at least one document: a chat offers "Use my library" only then. */
    val hasDocuments: Flow<Boolean>

    /**
     * Runs [block] with the library open on its embedder, which stays loaded until [block] ends: a search, or a whole
     * turn whose model may call the search tool.
     * @throws Exception when the library can't be opened (its embedder failed, another embedder built
     * it); [block] doesn't run then.
     */
    suspend fun <T> use(block: suspend (Library) -> T): T

    /** The whole text of [documentId], for a passage's surroundings; null once the document is gone. */
    suspend fun documentText(documentId: String): String?
}

/**
 * Whether a model calls tools, by its chat template's caps as its load reports them: llama-server parses tool calls
 * only from a template that writes them (`supports_tool_calls`), so a model without it gets the passages in its turn.
 */
fun callsTools(templateCaps: Map<String, Boolean>): Boolean = templateCaps["supports_tool_calls"] == true

/**
 * The passages a model without tools gets in its turn: before the person's words in the message the model reads, kept
 * with the question for the history after (never shown), so the system prompt and every earlier turn stay as they were
 * and the server's prompt cache keeps the chat's prefix.
 */
internal fun passagesPrompt(hits: List<Hit>): String = PASSAGES_INTRO + "\n\n" + hits.asContext()

/**
 * What a turn asks with from the library: the SDK's search [tool] (made for this turn, so its numbers start at [1] and
 * go on across its calls, D172), or the [passages] that go before the person's words.
 */
internal class TurnLibrary(val tool: TypedTool<SearchArgs, String>?, val passages: String?) {
    companion object {
        val None = TurnLibrary(null, null)
    }
}

/**
 * A chat's use of the library: its "Use my library" ([offered], [set]; a new chat's choice is [pending] until its first
 * message creates it), and what each turn gets ([forTurn]), with the passages it was shown kept as the reply's sources
 * ([found]). One per chat.
 */
internal class ChatLibraryUse(
    private val chats: ChatRepository,
    private val library: ChatLibrary?,
    private val callsTools: (ModelInfo) -> Boolean,
    /** A new chat's "Use my library" as it was before the process died. */
    restored: Boolean = false,
) {
    // user input: a new chat's "Use my library", until its first message creates the chat with it
    private val _pending = MutableStateFlow(restored)

    /** A new chat's "Use my library", until its first message creates the chat with it ([set] with 0 writes it). */
    val pending: StateFlow<Boolean> = _pending.asStateFlow()

    /** The passages the turn under way showed the model: its reply's sources. */
    val found = TurnSources()

    /** "Use my library" for the chat [chatId] names (0: not created yet); null while it isn't offered. */
    @OptIn(ExperimentalCoroutinesApi::class)
    fun offered(chatId: Flow<Long>): Flow<Boolean?> =
        combine(
            chatId.flatMapLatest { if (it == 0L) pending else chats.useLibrary(it) },
            library?.hasDocuments ?: flowOf(false),
        ) { on, offered -> on.takeIf { offered } }

    /** Turns "Use my library" on or off for chat [id], or for the new chat (0) it will be created with. */
    suspend fun set(id: Long, on: Boolean) {
        if (id == 0L) _pending.value = on else chats.setUseLibrary(id, on)
    }

    /** The library, when chat [id] (0: not created yet) answers from it. */
    private suspend fun inUse(id: Long): ChatLibrary? =
        library?.takeIf { (if (id == 0L) pending.value else chats.useLibrary(id).first()) && it.hasDocuments.first() }

    /** Whether chat [id]'s next turn reads passages of the library: nobody knows them before they are searched for. */
    suspend fun givesPassages(id: Long, info: ModelInfo): Boolean = inUse(id) != null && !callsTools(info)

    /**
     * Runs chat [id]'s turn, [turn], on a model whose load says [info], answering [question]: with nothing while "Use
     * my library" is off or the library is empty; on a model that calls tools, with the SDK's search tool, the
     * embedder held until the turn ends; else with the best passages for [question]. A library that can't be opened
     * or searched is left out, the turn goes on, and [onFailure] says so. [documents] are the passages of the chat's
     * own long documents: with any, the library gives passages too, after them in one numbered list, and never its
     * tool, whose numbers start at [1] again (D172): a citation could then mean two passages. Starts the turn's
     * [found] afresh.
     */
    suspend fun <T> forTurn(
        id: Long,
        info: ModelInfo,
        question: String,
        documents: List<Hit>,
        onFailure: (Exception) -> Unit,
        turn: suspend (TurnLibrary) -> T,
    ): T {
        found.clear()
        val library = inUse(id)
        if (documents.isNotEmpty() || (library != null && !callsTools(info))) {
            val hits = (documents + library?.let { searched(it, question, onFailure) }.orEmpty()).numbered()
            found.add(hits)
            return turn(TurnLibrary(null, hits.takeIf { it.isNotEmpty() }?.let(::passagesPrompt)))
        }
        if (library == null) return turn(TurnLibrary.None)
        var opened = false
        return try {
            library.use { open ->
                opened = true
                turn(TurnLibrary(open.searchTool(onHits = { found.add(it) }), null))
            }
        } catch (e: CancellationException) {
            throw e
        } catch (
            @Suppress("TooGenericExceptionCaught") e: Exception,
        ) {
            // only the library's opening is caught here: what the turn itself throws is the turn's
            if (opened) throw e
            onFailure(e)
            turn(TurnLibrary.None)
        }
    }

    /**
     * [user]'s question as [turn] asks it: with its passages, which ride before the words. [keep] keeps them.
     */
    fun ask(user: StoredMessage, turn: TurnLibrary): StoredMessage =
        user.copy(passages = turn.passages?.takeIf { it.isNotEmpty() })

    /**
     * Keeps [asked]'s passages on [user]'s row for the history; a question asked again without them (a regenerate with
     * the library off) loses the old ones.
     */
    suspend fun keep(user: StoredMessage, asked: StoredMessage) {
        val passages = asked.passages.orEmpty()
        if (passages != user.passages.orEmpty()) chats.update(user.id, MessageChange(passages = passages))
    }

    private suspend fun searched(library: ChatLibrary, question: String, onFailure: (Exception) -> Unit): List<Hit> {
        if (question.isBlank()) return emptyList()
        return try {
            library.use { it.search(question) }
        } catch (e: CancellationException) {
            throw e
        } catch (
            @Suppress("TooGenericExceptionCaught") e: Exception,
        ) {
            // a failed search answers without passages; onFailure says why
            onFailure(e)
            emptyList()
        }
    }
}

/**
 * The passages a turn showed the model, as the reply's sources, each numbered by its [Hit.rank]: its `[n]` in the
 * search tool's numbering (D172), or its place in the passages a model without tools was given. Written by the tool's
 * `onHits` and read when the reply ends, so it is locked.
 */
internal class TurnSources {
    private val sources = mutableListOf<Source>()

    @Synchronized fun clear() = sources.clear()

    @Synchronized fun add(hits: List<Hit>) {
        hits.mapTo(sources) { Source(it.rank, it.documentId, it.title, it.start, it.end, it.headings, it.text) }
    }

    /** What was found, and nothing after: the next turn starts empty. */
    @Synchronized fun take(): List<Source> = sources.toList().also { sources.clear() }
}

private const val PASSAGES_INTRO =
    "Passages from my library that may help with my message below. Answer from them where they help, and cite the " +
        "passages you used by number, as [n]."
