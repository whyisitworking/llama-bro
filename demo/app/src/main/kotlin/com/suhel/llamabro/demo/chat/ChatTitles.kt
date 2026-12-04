package com.suhel.llamabro.demo.chat

import android.util.Log
import com.suhel.llamabro.Model
import com.suhel.llamabro.ModelInfo
import com.suhel.llamabro.chat
import com.suhel.llamabro.chat.ChatEvent
import com.suhel.llamabro.chat.ChatRequest
import com.suhel.llamabro.chat.FinishReason
import com.suhel.llamabro.chat.Message
import com.suhel.llamabro.demo.data.ChatRepository
import com.suhel.llamabro.demo.data.Exchange
import com.suhel.llamabro.demo.runtime.ModelHost
import com.suhel.llamabro.hub.HfModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** Asks a loaded model for a title with a prompt; null when its answer was cut off. Tests replace it. */
typealias TitleAsker = suspend (Model, String) -> String?

/**
 * Upstream's title request (D220, `generateTitle` in b12979's `ui/apps/chat/src/lib/services/chat.service.ts`): one
 * user message, no system prompt or history, thinking off and no sampling of ours. The token limit is ours, since a
 * small model can loop (F113).
 */
internal suspend fun sdkTitle(model: Model, prompt: String): String? {
    val title = StringBuilder()
    var reason: FinishReason? = null
    val request =
        ChatRequest {
            messages(Message.user(prompt))
            reasoning { enableThinking = false }
            sampling { maxTokens = ChatTitle.MAX_TOKENS }
        }
    model.chat(request).collect { event ->
        when (event) {
            is ChatEvent.ContentDelta -> title.append(event.delta)
            is ChatEvent.Done -> reason = event.reason
            else -> Unit
        }
    }
    return title.toString().takeIf { reason == FinishReason.Stop }
}

/** The title's prompt and what is taken from the answer (D220). */
internal object ChatTitle {
    const val MAX_TOKENS = 32

    /** Upstream's; a shorter title keeps the first message's words. */
    private const val MIN_CHARS = 3

    /** Ours: longer than any title of the 6 to 8 words asked for. */
    private const val MAX_CHARS = 80

    /** The smallest model that writes titles: a 0.8B's were often wrong, or copied the chat's words (F206). */
    private const val MIN_PARAMETERS = 1_000_000_000L

    /** Whether the model in [info] is big enough to write a title; a chat of a smaller one keeps its first words. */
    fun isWrittenBy(info: ModelInfo): Boolean = isWrittenBy(info.parameterCount)

    /** The same, for a model of [parameters]. */
    fun isWrittenBy(parameters: Long): Boolean = parameters >= MIN_PARAMETERS

    private val prefix = Regex("^(Title:|Subject:|Topic:)\\s*", RegexOption.IGNORE_CASE)
    private val quotes = Regex("^\"|\"$")

    /** Upstream's prompt, word for word (`title-generation.constants.ts`, b12979). */
    fun prompt(exchange: Exchange): String =
        "Based on the following interaction, generate a short, concise title (maximum 6-8 words) that captures the " +
            "main topic. Return ONLY the title text, nothing else. Do not use quotes.\n\n" +
            "User: ${exchange.question}\n\nAssistant: ${exchange.reply}\n\nTitle:"

    /** The title in [answer], cleaned as upstream cleans it, on one line; null when it can't be a title. */
    fun of(answer: String): String? =
        answer
            .trim()
            .replace(prefix, "")
            .lineSequence()
            .firstOrNull { it.isNotBlank() }
            ?.trim()
            ?.replace(quotes, "")
            ?.trim()
            ?.takeIf { it.length in MIN_CHARS..MAX_CHARS }
}

/**
 * Titles chats with the model, in the background (D220). A title is not a turn: it isn't counted in [activeTurns], so
 * no reply is said to be written and the model can still be unloaded under it ([ModelHost.borrow]). There is one
 * request at a time, for the chat whose reply finished last ([want]), and only while nothing else has a use for the
 * model: no turn or audio hold, no held message about to be answered ([heldBack]), nothing [served]. When that changes
 * the request is cancelled, and it starts again once the model is free. It runs on [scope], the app's, so it goes on
 * when its chat is left (amends D56). With no [ask] there are no titles, and a model that [writesTitles] refuses is
 * never asked: its chat stays open to one from a later reply's model.
 */
internal class ChatTitles(
    private val chats: ChatRepository,
    private val host: ModelHost,
    private val ask: TitleAsker?,
    private val writesTitles: (ModelInfo) -> Boolean,
    activeTurns: Flow<Int>,
    served: Flow<HfModel?>,
    scope: CoroutineScope,
) {
    /** A chat to title, with the model that wrote its reply. Compared by identity: each finished reply asks anew. */
    private class Wanted(val chatId: Long, val key: HfModel)

    // the engine's own source: set by a finished reply, cleared once it is dealt with
    private val wanted = MutableStateFlow<Wanted?>(null)

    /** How many queues of held messages and rewrites are under way. The engine's own count, in and out. */
    private val heldBack = MutableStateFlow(0)

    // the engine's own source: the chat whose title is being written, so [forget] waits for that one alone
    private val writing = MutableStateFlow<Long?>(null)

    init {
        if (ask != null) {
            scope.launch {
                val free =
                    combine(activeTurns, served, heldBack) { turns, model, queues ->
                        turns == 0 && model == null && queues == 0
                    }
                combine(wanted, free) { chat, isFree -> chat.takeIf { isFree } }
                    .distinctUntilChanged()
                    .collectLatest { chat -> if (chat != null) write(chat, ask) }
            }
        }
    }

    /** A reply by [key]'s model finished in [chatId]: its title is asked for once the model is free. */
    fun want(chatId: Long, key: HfModel) {
        wanted.value = Wanted(chatId, key)
    }

    /**
     * Drops [chatId]'s request and waits until none of it is left, so a title made from rows about to go (a delete, an
     * edit, a regenerate) is never written after them.
     */
    suspend fun forget(chatId: Long) {
        wanted.update { it?.takeUnless { chat -> chat.chatId == chatId } }
        writing.first { it != chatId }
    }

    /**
     * No title starts while [block] runs: between one held message's reply and the next, it would only be cancelled,
     * having pushed the chat out of the model's one slot (D17).
     */
    suspend fun <T> holdBack(block: suspend () -> T): T {
        heldBack.update { it + 1 }
        try {
            return block()
        } finally {
            heldBack.update { it - 1 }
        }
    }

    private suspend fun write(chat: Wanted, ask: TitleAsker) {
        // set before [wanted] is read, as [forget] clears [wanted] before it reads this: one of them sees the other
        writing.value = chat.chatId
        try {
            if (wanted.value !== chat) return
            try {
                val exchange = chats.exchangeToTitle(chat.chatId)
                if (exchange != null) {
                    host.borrow(chat.key) { model ->
                        if (writesTitles(model.info)) title(chat.chatId, exchange, model, ask)
                    }
                }
            } catch (e: CancellationException) {
                throw e // still wanted: it starts again when the model is free
            } catch (
                @Suppress("TooGenericExceptionCaught") e: Exception,
            ) {
                // the database refused it: the chat keeps its first words, and the next finished reply tries again
                Log.w("ChatTitles", "not titled: ${e.javaClass.simpleName}")
            }
            wanted.compareAndSet(chat, null)
        } finally {
            writing.value = null
        }
    }

    /** Asks and stores the title; an answer that is no title, or an error, settles the chat on the words it has. */
    private suspend fun title(chatId: Long, exchange: Exchange, model: Model, ask: TitleAsker) {
        val title =
            try {
                ask(model, ChatTitle.prompt(exchange))?.let(ChatTitle::of)
            } catch (e: CancellationException) {
                throw e
            } catch (
                @Suppress("TooGenericExceptionCaught") e: Exception,
            ) {
                // a title is a nicety: any failure leaves the chat untitled
                Log.w("ChatTitles", "no title: ${e.javaClass.simpleName}")
                null
            }
        if (title != null) chats.writeTitle(chatId, title) else chats.closeTitle(chatId)
    }
}
