package com.suhel.llamabro.demo.designsystem.samples

import android.content.res.Configuration
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.suhel.llamabro.demo.designsystem.components.TextAction
import com.suhel.llamabro.demo.designsystem.foundation.DemoTheme
import com.suhel.llamabro.demo.designsystem.foundation.LocalAnimatorDurationScale
import com.suhel.llamabro.demo.designsystem.patterns.chat.LimitLine
import com.suhel.llamabro.demo.designsystem.patterns.voice.MicOff
import com.suhel.llamabro.demo.designsystem.patterns.voice.VoicePhase
import com.suhel.llamabro.demo.designsystem.patterns.voice.VoiceView
import com.suhel.llamabro.demo.designsystem.patterns.voice.VoiceViewActions
import com.suhel.llamabro.demo.designsystem.patterns.voice.VoiceViewState

/** The states of voice mode's view (D100, D191) that have a golden, each as it looks. */
internal enum class VoiceSampleState {
    /** The model loads and the session opens; the microphone is on. */
    Opening,

    /** The microphone is open and waiting for a turn. */
    Listening,

    /** A turn has started: the halo shows and a pause will send it. */
    Hearing,

    /** The turn was sent and the reply hasn't begun. */
    Thinking,

    /** The reply plays, and talking over it would stop it. */
    Speaking,

    /** The reply plays with the microphone muted: only the logo stops it. */
    SpeakingMuted,

    /** The person muted the microphone. */
    Muted,

    /** Voice mode muted itself after two quiet minutes. */
    MutedQuiet,

    /** The model didn't start: the microphone is off and the line says why, with Try again. */
    Problem,
}

private const val SAMPLE_MODEL = "LFM3 Omni 2B"
private const val SAMPLE_VOICE = "female"
private const val ASKED = "Can you tell me a short story about a lighthouse keeper who finds a message in a bottle?"
private const val CAPTION =
    "The lighthouse keeper discovers a bottle with a message inside. He reads it, and the keeper " +
        "realizes the message is a warning about a storm coming tonight."

private fun VoiceSampleState.view(): VoiceViewState =
    when (this) {
        VoiceSampleState.Opening -> {
            VoiceViewState(
                SAMPLE_MODEL,
                SAMPLE_VOICE,
                VoicePhase.Opening,
                note = "Voice starts fresh: it doesn't see the messages above.",
            )
        }

        VoiceSampleState.Listening -> {
            VoiceViewState(SAMPLE_MODEL, SAMPLE_VOICE, VoicePhase.Listening, level = 0.3f)
        }

        VoiceSampleState.Hearing -> {
            VoiceViewState(SAMPLE_MODEL, SAMPLE_VOICE, VoicePhase.Listening, level = 0.6f, hearing = true)
        }

        VoiceSampleState.Thinking -> {
            VoiceViewState(SAMPLE_MODEL, SAMPLE_VOICE, VoicePhase.Thinking, userWords = ASKED)
        }

        VoiceSampleState.Speaking -> {
            VoiceViewState(
                SAMPLE_MODEL,
                SAMPLE_VOICE,
                VoicePhase.Speaking,
                level = 0.4f,
                userWords = ASKED,
                caption = CAPTION,
            )
        }

        VoiceSampleState.SpeakingMuted -> {
            VoiceViewState(
                SAMPLE_MODEL,
                SAMPLE_VOICE,
                VoicePhase.Speaking,
                level = 0.4f,
                userWords = ASKED,
                caption = CAPTION,
                mutedBy = MicOff.You,
            )
        }

        VoiceSampleState.Muted -> {
            VoiceViewState(
                SAMPLE_MODEL,
                SAMPLE_VOICE,
                VoicePhase.Idle,
                note = "Voice starts fresh: it doesn't see the messages above.",
                mutedBy = MicOff.You,
            )
        }

        VoiceSampleState.MutedQuiet -> {
            VoiceViewState(SAMPLE_MODEL, SAMPLE_VOICE, VoicePhase.Idle, mutedBy = MicOff.Quiet)
        }

        VoiceSampleState.Problem -> {
            // a session that failed to open has no voice to name
            VoiceViewState(SAMPLE_MODEL, null, VoicePhase.Idle, mutedBy = MicOff.Problem)
        }
    }

/** Voice mode's view in [state], as on a phone; the logo holds still so the frames are stable. */
@Composable
internal fun VoiceModeSample(state: VoiceSampleState) {
    val actions = VoiceViewActions({}, {}, {})
    val notice: (@Composable () -> Unit)? =
        if (state == VoiceSampleState.Problem) {
            { LimitLine("Voice couldn't start.", TextAction("Try again") {}) }
        } else {
            null
        }
    CompositionLocalProvider(
        LocalAnimatorDurationScale provides 0f,
    ) { VoiceView(state.view(), actions, notice = notice) }
}

/** Every state one under another, for the gallery, each as tall as a phone's view. */
@Composable
internal fun VoiceModeSamples() {
    Column {
        for (state in VoiceSampleState.entries) {
            Box(Modifier.fillMaxWidth().height(VOICE_SAMPLE_HEIGHT.dp)) { VoiceModeSample(state) }
        }
    }
}

/** A phone's height: the goldens and the gallery's views. */
internal const val VOICE_SAMPLE_HEIGHT = 780

/** Light and dark at a phone's size. */
@Preview(name = "Light", widthDp = 360, heightDp = VOICE_SAMPLE_HEIGHT)
@Preview(
    name = "Dark",
    widthDp = 360,
    heightDp = VOICE_SAMPLE_HEIGHT,
    uiMode = Configuration.UI_MODE_NIGHT_YES,
)
private annotation class VoiceModePreviews

@VoiceModePreviews
@Composable
private fun VoiceOpeningPreview() = DemoTheme { VoiceModeSample(VoiceSampleState.Opening) }

@VoiceModePreviews
@Composable
private fun VoiceListeningPreview() = DemoTheme { VoiceModeSample(VoiceSampleState.Listening) }

@VoiceModePreviews
@Composable
private fun VoiceHearingPreview() = DemoTheme { VoiceModeSample(VoiceSampleState.Hearing) }

@VoiceModePreviews
@Composable
private fun VoiceThinkingPreview() = DemoTheme { VoiceModeSample(VoiceSampleState.Thinking) }

@VoiceModePreviews
@Composable
private fun VoiceSpeakingPreview() = DemoTheme { VoiceModeSample(VoiceSampleState.Speaking) }

@VoiceModePreviews
@Composable
private fun VoiceSpeakingMutedPreview() = DemoTheme { VoiceModeSample(VoiceSampleState.SpeakingMuted) }

@VoiceModePreviews
@Composable
private fun VoiceMutedPreview() = DemoTheme { VoiceModeSample(VoiceSampleState.Muted) }

@VoiceModePreviews
@Composable
private fun VoiceMutedQuietPreview() = DemoTheme { VoiceModeSample(VoiceSampleState.MutedQuiet) }

@VoiceModePreviews
@Composable
private fun VoiceProblemPreview() = DemoTheme { VoiceModeSample(VoiceSampleState.Problem) }
