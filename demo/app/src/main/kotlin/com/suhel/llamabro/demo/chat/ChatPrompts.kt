package com.suhel.llamabro.demo.chat

import com.suhel.llamabro.Model
import com.suhel.llamabro.conversation
import com.suhel.llamabro.demo.data.StoredMessage
import com.suhel.llamabro.hub.HfModel
import com.suhel.llamabro.typed.tool

/** The chat whose message is asked ([id]; 0 is one not created yet), and the loaded [model] it is asked of. */
internal class Asking(val id: Long, val key: HfModel, val model: Model)

/**
 * What a chat's conversation was made for: the model's [key]; its [loaded] model (a conversation lives inside one
 * load: after a release the same key loads a new model and the old conversation is closed with the old one, so it
 * is rebuilt from the stored rows); the [system] prompt (Settings › Instructions opens over the chat, which stays
 * open, so a changed setting applies at the next turn); and whether it has the library's search [tools].
 */
internal data class MadeFor(val key: HfModel, val loaded: Model, val system: String?, val tools: Boolean)

/**
 * Makes a chat's prompts, and keeps the conversation of its last turn for the next, so the server's prompt cache keeps
 * its prefix. Confined to the chat's thread.
 */
internal class ChatPrompts(
    private val system: suspend () -> String?,
    private val options: suspend (Asking) -> TurnOptions,
) {
    private var kept: TurnPrompt? = null

    /**
     * What [asked]'s turn sends, after what the model has seen of [rows]. Its conversation is the kept one while what
     * it was made for ([MadeFor]) is the same, else a new one. With the [library]'s search tool it is always new: the
     * tool is made for the turn, so its numbers start at [1] (D172). Nothing is kept here: it may only be counted.
     */
    suspend fun of(asking: Asking, rows: List<StoredMessage>, asked: StoredMessage, library: TurnLibrary): TurnPrompt {
        val model = asking.model
        val madeFor = MadeFor(asking.key, model, system(), tools = library.tool != null)
        val turn = History.turn(seenBefore(rows, asked), asked, hears = model.info.supportsAudio)
        val conversation =
            kept?.takeIf { library.tool == null && it.madeFor == madeFor }?.conversation
                ?: model.conversation(madeFor.system, turn.history) { library.tool?.let { tool(it) } }
        return TurnPrompt(conversation, turn.question, options(asking), madeFor)
    }

    /** [prompt] is sent: its conversation is the next turn's too. */
    fun keep(prompt: TurnPrompt) {
        kept = prompt
    }

    /** The rows changed under the kept conversation, or a turn didn't end well: the next is made from the rows. */
    fun forget() {
        kept = null
    }
}
