package com.suhel.llamabro.demo.designsystem.samples

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import com.suhel.llamabro.demo.designsystem.foundation.DemoSize
import com.suhel.llamabro.demo.designsystem.foundation.DemoSpacing
import com.suhel.llamabro.demo.designsystem.foundation.DemoTheme
import com.suhel.llamabro.demo.designsystem.patterns.chat.ComposerBar
import com.suhel.llamabro.demo.designsystem.patterns.chat.ComposerState
import com.suhel.llamabro.demo.designsystem.patterns.chat.ComposerVoiceActions
import com.suhel.llamabro.demo.designsystem.patterns.chat.DictationBar
import com.suhel.llamabro.demo.designsystem.patterns.chat.MicGesture
import com.suhel.llamabro.demo.designsystem.patterns.chat.RecordingState
import com.suhel.llamabro.demo.designsystem.patterns.chat.ThinkLevel
import com.suhel.llamabro.demo.designsystem.patterns.chat.rememberMicGesture

/**
 * The message bar's voice states, for a model that hears (D76, D140, D192) and for one that also thinks and talks
 * (D100), whose last slot stays empty while the mic is used: the mic, its line, a recording that goes on without the
 * finger, one that stopped and waits, one being sent, and dictation. [ComposerHeldSamples] has the held ones.
 */
@Composable
internal fun ComposerVoiceSamples() {
    SampleFrame {
        MicSamples()
        // locked, or recorded by the mic's action; then in its last seconds, stopped, and being sent
        SampleVoiceBar(Hears.copy(recording = RecordingState(SampleLevels, "0:42", live = true)))
        SampleVoiceBar(Talks.copy(recording = RecordingState(SampleLevels, "0:42", live = true)))
        SampleVoiceBar(Hears.copy(recording = RecordingState(SampleLevels, "1:52", live = true, nearEnd = true)))
        SampleVoiceBar(Hears.copy(recording = RecordingState(SampleLevels, "0:42", live = false)))
        SampleVoiceBar(Hears.copy(recording = RecordingState(SampleLevels, "0:42", live = false, settling = true)))
        SampleVoiceBar(
            Hears.copy(dictation = DictationBar("", emptyList(), "0:00", listening = true, preparing = true)),
        )
        SampleVoiceBar(Hears.copy(dictation = DictationBar(WORDS, SampleLevels, "0:04", listening = true)))
        SampleVoiceBar(Talks.copy(dictation = DictationBar(WORDS, SampleLevels, "0:04", listening = true)))
        SampleVoiceBar(Hears.copy(dictation = DictationBar(WORDS, SampleLevels, "0:06", listening = false)))
    }
}

/** The message bar while a finger holds the mic, with the lock over it. */
@Composable
internal fun ComposerHeldSamples() {
    SampleFrame { HeldSamples() }
}

/** The mic at rest, and with the line that shows until a voice message has been recorded. */
@Composable
internal fun MicSamples() {
    SampleVoiceBar(Hears)
    SampleVoiceBar(Hears.copy(micHint = true))
    SampleVoiceBar(Talks)
    SampleVoiceBar(Talks.copy(micHint = true))
}

/**
 * The bar while a finger holds the recording: still, slid halfway to cancel and to lock, and at the length limit; then
 * just after it lifts.
 */
@Composable
internal fun HeldSamples() {
    val recording = RecordingState(SampleLevels, "0:04", live = true)
    SampleVoiceBar(Hears.copy(recording = recording), held = {})
    SampleVoiceBar(Talks.copy(recording = recording), held = {})
    SampleVoiceBar(
        Talks.copy(recording = recording),
        held = { mic -> mic.move(Offset(mic.limits.toCancel / 2 * if (mic.limits.rtl) 1 else -1, 0f)) },
    )
    SampleVoiceBar(
        Hears.copy(recording = recording),
        held = { mic -> mic.move(Offset(0f, -mic.limits.toLock / 2)) },
    )
    // there is nothing more to record, so no lock to slide to, and lifting the finger sends
    SampleVoiceBar(
        Hears.copy(recording = RecordingState(SampleLevels, "2:00", live = false, nearEnd = true)),
        held = {},
    )
    // the finger has lifted: it is being sent
    SampleVoiceBar(
        Talks.copy(recording = recording.copy(live = false, settling = true)),
        held = { mic -> mic.up(atMillis = 1_000) },
    )
}

private const val WORDS = "Remind me to call the bank tomorrow"

private val Hears = ComposerState("", canAttach = true, think = null, busy = false, canRecord = true)
private val Talks = Hears.copy(think = ThinkLevel.Off, canTalk = true)
private val SampleVoice = ComposerVoiceActions.None.copy(onDictate = {})

/** A bar whose mic is held, then moved as [held] says; at rest when it is null. */
@Composable
private fun SampleVoiceBar(state: ComposerState, held: ((MicGesture) -> Unit)? = null) {
    val gesture = rememberMicGesture()
    val mic =
        remember(gesture) {
            gesture.apply {
                if (held != null) {
                    down(atMillis = 0)
                    timeout(started = true)
                    held(this)
                }
            }
        }
    ComposerBar(
        state = state,
        placeholder = "Message Omni",
        onTextChange = {},
        onSend = {},
        onStop = {},
        onAttach = {},
        onThink = {},
        mic = mic,
        modifier =
            Modifier
                .fillMaxWidth()
                // the held mic's lock floats over the bar
                .padding(top = if (held != null) DemoSize.target else DemoSpacing.none),
        voice = SampleVoice,
    )
}

@LightDarkPreviews
@Composable
private fun ComposerVoicePreview() = DemoTheme { ComposerVoiceSamples() }

@LightDarkPreviews
@Composable
private fun ComposerHeldPreview() = DemoTheme { ComposerHeldSamples() }
