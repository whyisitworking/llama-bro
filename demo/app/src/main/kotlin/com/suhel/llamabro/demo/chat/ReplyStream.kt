package com.suhel.llamabro.demo.chat

import androidx.tracing.trace
import com.suhel.llamabro.demo.data.MessageState
import com.suhel.llamabro.demo.data.StoredMessage
import com.suhel.llamabro.demo.runtime.Limit
import com.suhel.llamabro.demo.runtime.Limits
import com.suhel.llamabro.demo.runtime.StoredFailure
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** How a reply ended, once it is stored. */
internal sealed interface ReplyEnd {
    data object Whole : ReplyEnd

    /** It failed, or filled the context; [limit] is the line to show, if there is one. */
    class Failed(val limit: Limit?) : ReplyEnd
}

/** Streams a turn's reply into its row, and stores how it ended whatever happens. */
internal class ReplyStream(
    private val streamer: Streamer,
    private val replies: ReplyWriter,
    private val scope: CoroutineScope,
) {
    /**
     * Streams [prompt]'s reply into row [replyId], which answers [user], through [draft]. [modelName] names the model
     * in a failure. A cancelled one is stored as stopped, and the cancellation goes on.
     */
    suspend fun run(
        prompt: TurnPrompt,
        replyId: Long,
        user: StoredMessage,
        draft: ReplyDraft,
        modelName: () -> String,
    ): ReplyEnd {
        val ticker = scope.launch { replies.showAndSave(draft, replyId) }
        return try {
            streamer(prompt.conversation, prompt.text, prompt.media, prompt.options).collect {
                trace("ChatEngine.onDelta") { draft.accept(it) }
            }
            ticker.cancel()
            if (draft.filledContext) {
                // no room to continue: it ends as a chat too long for the model, with its way out
                val limit = Limits.contextExceeded(modelName())
                replies.finish(replyId, user, draft.failed(StoredFailure.encode(limit.line)))
                ReplyEnd.Failed(limit)
            } else {
                replies.finish(replyId, user, draft.ended(MessageState.Done))
                ReplyEnd.Whole
            }
        } catch (e: CancellationException) {
            ticker.cancel()
            withContext(NonCancellable) { replies.finish(replyId, user, draft.ended(MessageState.Stopped)) }
            throw e
        } catch (
            @Suppress("TooGenericExceptionCaught") e: Exception,
        ) {
            // any failure ends the reply as failed, with a limit line where one fits
            ticker.cancel()
            val limit = Limits.forLoadFailure(modelName(), e)
            replies.finish(replyId, user, draft.failed(limit?.line?.let(StoredFailure::encode)))
            ReplyEnd.Failed(limit)
        }
    }
}
