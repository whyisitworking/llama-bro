package com.suhel.llamabro.demo.ui.chat

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.suhel.llamabro.demo.chat.LimitAction
import com.suhel.llamabro.demo.designsystem.components.TextAction
import com.suhel.llamabro.demo.designsystem.patterns.chat.LimitLine
import com.suhel.llamabro.demo.designsystem.patterns.voice.VoiceDialog
import com.suhel.llamabro.demo.designsystem.patterns.voice.VoicePhase
import com.suhel.llamabro.demo.designsystem.patterns.voice.VoiceViewActions
import com.suhel.llamabro.demo.designsystem.patterns.voice.VoiceViewState
import com.suhel.llamabro.demo.voice.HandsFreeEar
import com.suhel.llamabro.demo.voice.MicOff
import com.suhel.llamabro.demo.voice.VoiceConversation
import com.suhel.llamabro.demo.voice.VoiceStage
import com.suhel.llamabro.demo.designsystem.patterns.voice.MicOff as ViewMicOff

/**
 * Voice mode over the chat (demo design §4.8, D100): [conversation]'s state in the design system's voice view, named
 * [model]. Leaving the screen (Home, a call, the lock) pauses it: recording and playback stop and the model is let go,
 * and coming back listens again if the microphone was on (D191). A limit line's Retry turns the microphone on and
 * opens the session again; its other actions go to [onLimitAction] (the app's settings for a refused microphone).
 */
@Composable
fun VoiceHost(
    conversation: VoiceConversation,
    model: String,
    startsFresh: Boolean,
    onClose: () -> Unit,
    onLimitAction: (LimitAction) -> Unit,
) {
    val ui by conversation.ui.collectAsStateWithLifecycle()
    val limit by conversation.limit.collectAsStateWithLifecycle()
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) { conversation.pause() }
    LifecycleEventEffect(Lifecycle.Event.ON_START) { conversation.resume() }
    val actions =
        remember(conversation, onClose) {
            VoiceViewActions(onClose, conversation::setMic, conversation::stopReply)
        }
    VoiceDialog(
        VoiceViewState(
            model,
            ui.voice,
            ui.phase.view(),
            ui.level,
            ui.userWords,
            ui.caption,
            FRESH_NOTE.takeIf { startsFresh },
            ui.mutedBy?.view(),
            ui.hearing,
            HandsFreeEar.IDLE_MS / MILLIS_PER_MINUTE,
        ),
        actions,
        Modifier.testTag("voice_mode"),
        notice =
            limit?.let { line ->
                {
                    LimitLine(
                        line.line,
                        TextAction(line.actionLabel) {
                            when (line.action) {
                                LimitAction.Retry -> conversation.retry()
                                LimitAction.Dismiss -> conversation.dismissLimit()
                                else -> onLimitAction(line.action)
                            }
                        },
                        modifier = Modifier.testTag("voice_limit"),
                        onDismiss = conversation::dismissLimit.takeIf { line.dismissible },
                    )
                }
            },
    )
}

/** Voice mode's open conversation over the chat, while there is one (D100). */
@Composable
fun VoiceOverlay(vm: ChatViewModel, model: String, onLimitAction: (LimitAction) -> Unit) {
    val open by vm.voiceMode.open.collectAsStateWithLifecycle()
    open?.let { VoiceHost(it.conversation, model, it.startsFresh, vm.voiceMode::close, onLimitAction) }
}

private const val MILLIS_PER_MINUTE = 60_000

/** Upstream's conversation starts without the chat's earlier messages (D100): said once, quietly. */
private const val FRESH_NOTE = "Voice starts fresh: it doesn't see the messages above."

private fun VoiceStage.view(): VoicePhase =
    when (this) {
        VoiceStage.Opening -> VoicePhase.Opening
        VoiceStage.Listening -> VoicePhase.Listening
        VoiceStage.Thinking -> VoicePhase.Thinking
        VoiceStage.Speaking -> VoicePhase.Speaking
        VoiceStage.Idle -> VoicePhase.Idle
    }

private fun MicOff.view(): ViewMicOff =
    when (this) {
        MicOff.You -> ViewMicOff.You
        MicOff.Quiet -> ViewMicOff.Quiet
        MicOff.Noise -> ViewMicOff.Noise
        MicOff.Problem -> ViewMicOff.Problem
    }
