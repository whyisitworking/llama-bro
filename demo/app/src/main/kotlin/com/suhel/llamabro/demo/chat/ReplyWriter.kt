package com.suhel.llamabro.demo.chat

import com.suhel.llamabro.demo.data.ChatRepository
import com.suhel.llamabro.demo.data.MessageChange
import com.suhel.llamabro.demo.data.MessageState
import com.suhel.llamabro.demo.data.StoredMessage
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.isActive

/** Shows a reply in [streaming] and saves it as it arrives, and stores how it ended with the sources it [found]. */
internal class ReplyWriter(
    private val chats: ChatRepository,
    private val streaming: MutableStateFlow<StreamingReply?>,
    private val found: TurnSources,
    private val clock: () -> Long,
    private val frameMillis: Long,
    private val writeMillis: Long,
) {
    /** Every frame, shows what arrived; every [writeMillis], saves it too. Runs until the reply ends. */
    suspend fun showAndSave(draft: ReplyDraft, replyId: Long) {
        var lastWrite = clock()
        while (currentCoroutineContext().isActive) {
            delay(frameMillis)
            if (!draft.takeIfDirty()) continue
            streaming.value = draft.shown(replyId)
            if (clock() - lastWrite >= writeMillis) {
                lastWrite = clock()
                chats.update(replyId, draft.progress())
            }
        }
    }

    /** Stores how the reply ended, marks the question answered and stops showing the stream. */
    suspend fun finish(replyId: Long, user: StoredMessage, change: MessageChange) {
        val sources = found.take()
        chats.update(replyId, if (sources.isEmpty()) change else change.copy(sources = sources))
        chats.update(user.id, MessageChange(state = MessageState.Done))
        streaming.value = null
    }
}
