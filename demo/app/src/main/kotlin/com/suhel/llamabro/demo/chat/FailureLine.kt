package com.suhel.llamabro.demo.chat

import com.suhel.llamabro.demo.data.MessageKind
import com.suhel.llamabro.demo.data.MessageState
import com.suhel.llamabro.demo.data.StoredMessage
import com.suhel.llamabro.demo.runtime.Limit
import com.suhel.llamabro.demo.runtime.LimitAction
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update

/** What Try again is for. */
enum class RetryTarget {
    /** The message in the bar, which wasn't taken: it is sent again. */
    Draft,

    /** Dictation or reading aloud, which the person starts again: there is nothing of the chat's to retry. */
    Audio,

    /** A stored message that waits: it is answered, and nothing is cut. */
    Held,

    /** The last reply, which is replaced. */
    Reply,
}

/**
 * What a chat's [limit] line is about, when that isn't a message of the chat's. It is remembered with the line itself,
 * so it means nothing once another line has taken its place.
 */
internal class FailureLine(private val limit: MutableStateFlow<Limit?>, scope: CoroutineScope) {
    private class Failure(val limit: Limit, val target: RetryTarget)

    // the engine's own source: set by what failed
    private val failure = MutableStateFlow<Failure?>(null)

    /** The line there is now is about [target]. */
    fun isAbout(target: RetryTarget) {
        failure.value = limit.value?.let { Failure(it, target) }
    }

    /** What Try again is for: what the line is about, else one of [messages] that waits, else the last reply. */
    fun target(messages: List<StoredMessage>): RetryTarget {
        val failed = failure.value?.takeIf { it.limit === limit.value }
        val waits = messages.any { it.kind == MessageKind.User && it.state == MessageState.Held }
        return failed?.target ?: if (waits) RetryTarget.Held else RetryTarget.Reply
    }

    // eagerly: the view model reads its value directly, when the bar is drawn and when it sends

    /** The draft's document waits for the embedder: until it is on the phone, or the document goes. */
    val draftNeedsEmbedder: StateFlow<Boolean> =
        combine(limit, failure) { now, failed ->
            failed?.target == RetryTarget.Draft && now === failed.limit && now.action == LimitAction.GetEmbedder
        }.stateIn(scope, SharingStarted.Eagerly, false)

    /** Takes the line away if it is still the one remembered; a line about the chat's messages stays. */
    fun forget() {
        val failed = failure.value ?: return
        failure.value = null
        limit.update { it.takeUnless { now -> now === failed.limit } }
    }
}
