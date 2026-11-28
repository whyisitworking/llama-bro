package com.suhel.llamabro.demo.voice

import com.suhel.llamabro.demo.eventually
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/** What the voice mode microphone's tests share (D191): the view's invariants, and waiting for the ear. */
abstract class MicVoiceFixture : VoiceConversationFixture() {
    /** Collects every state voice mode shows, noting any that breaks the view's invariants (VoiceUi). */
    protected fun watchInvariants(voice: VoiceConversation): List<String> {
        val broken = java.util.Collections.synchronizedList(mutableListOf<String>())
        scope.launch(Dispatchers.Default) {
            voice.ui.collect {
                if (it.phase == VoiceStage.Listening && !it.micOn) broken += "listening with the mic off: $it"
                if (it.hearing && it.phase != VoiceStage.Listening) broken += "hearing while not listening: $it"
            }
        }
        // checked as the speaker is written to, not as the view is collected, which lags: a reply that plays is Speaking
        speaker.onWrite = {
            val phase = voice.ui.value.phase
            if (phase == VoiceStage.Thinking) broken += "a reply is playing while the phase is Thinking"
        }
        return broken
    }

    /** Waits until the [opens]th microphone is open and voice mode shows Listening. */
    protected suspend fun listening(voice: VoiceConversation, opens: Int = 1) =
        eventually("listening") { mic.opens.get() == opens && voice.ui.value.phase == VoiceStage.Listening }
}
