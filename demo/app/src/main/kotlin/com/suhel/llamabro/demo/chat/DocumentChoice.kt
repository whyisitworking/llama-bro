package com.suhel.llamabro.demo.chat

import android.util.Log
import com.suhel.llamabro.LlamaBroException
import com.suhel.llamabro.Model
import com.suhel.llamabro.demo.runtime.DocumentLimits
import com.suhel.llamabro.demo.runtime.Limit

/** Whether a message's document goes whole, or why that isn't decided. */
sealed interface DocumentChoice {
    /** It goes [whole], or is searched. */
    data class Made(val whole: Boolean) : DocumentChoice

    /** The turn makes it: part of what it reads isn't known before its searches. */
    data object InTheTurn : DocumentChoice

    class Refused(val limit: Limit) : DocumentChoice
}

/** Whether a turn's prompt leaves room for its reply. */
sealed interface Room {
    data object Enough : Room

    data object TooLittle : Room

    /** The prompt couldn't be counted. */
    class Unknown(val limit: Limit) : Room
}

/** The reply's room is at most this share of the context, or a small context would send nothing whole. */
private const val REPLY_SHARE = 4

/** The room this prompt leaves in [model]'s context for a reply of at most [reply] tokens. */
internal suspend fun TurnPrompt.room(model: Model, reply: Int): Room =
    try {
        val context = model.loadReport.contextSize
        // with its pictures, recordings and tools (F207)
        val tokens = conversation.countTokens(text, *media, options = options.configure())
        if (tokens + minOf(reply, context / REPLY_SHARE) <= context) Room.Enough else Room.TooLittle
    } catch (e: LlamaBroException.InvalidRequest) {
        notCounted(e, unreadableMedia = hasUnreadableMedia(model))
    } catch (e: LlamaBroException) {
        notCounted(e)
    }

private fun notCounted(e: LlamaBroException, unreadableMedia: Boolean = false): Room {
    Log.w("TurnPrompt", "a prompt wasn't counted: ${e.javaClass.simpleName}")
    return Room.Unknown(if (unreadableMedia) DocumentLimits.unreadableMedia() else DocumentLimits.notSearched())
}
