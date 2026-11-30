package com.suhel.llamabro.demo.ui.chat

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch

/**
 * The line that a hold on the mic records a voice message (D192): shown until one has been sent, and again, until the
 * mic is next used, after a hold that could only ask for the microphone or a tap where there is no dictation.
 */
class MicHint(
    /** No voice message has been sent yet, as the settings keep it. */
    unseen: Flow<Boolean>,
    private val onSeen: suspend () -> Unit,
    /** The app's scope: it is remembered also when the chat closes meanwhile. */
    private val background: CoroutineScope,
) {
    // user input: the line is wanted again
    private val again = MutableStateFlow(false)

    val shown: Flow<Boolean> = combine(unseen, again) { unseen, again -> unseen || again }

    fun showAgain() {
        again.value = true
    }

    /** Dictation or a recording started. */
    fun micUsed() {
        again.value = false
    }

    /** A voice message was sent: the line has taught what it teaches. A hold by accident sends none. */
    fun learnt() {
        background.launch { onSeen() }
    }
}
