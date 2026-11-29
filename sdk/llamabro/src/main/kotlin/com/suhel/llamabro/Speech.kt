package com.suhel.llamabro

import androidx.annotation.CheckResult
import com.suhel.llamabro.audio.SpeechAudio
import com.suhel.llamabro.audio.SpeechConfig
import com.suhel.llamabro.internal.ErrorMapping
import com.suhel.llamabro.internal.JsonMergePatch
import com.suhel.llamabro.internal.Media
import com.suhel.llamabro.internal.WavStream
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/**
 * Speaks [text] ([D139](https://github.com/whyisitworking/llama-bro/blob/main/docs/decisions.md#d139)): upstream's
 * `POST /v1/audio/speech`, streamed, on a model that speaks (LFM3-Omni, Kokoro, Qwen3-TTS, …). The flow emits the
 * speech as it is made, as [SpeechAudio] pieces of 16-bit PCM; collecting it runs the request, and cancelling the
 * collector stops it. Nothing in [configure] is set for the app: an unset field keeps the model's default, and a
 * setting the model doesn't take is refused by upstream.
 *
 * @throws IllegalArgumentException at once if [SpeechConfig.Builder.voice] isn't one of [ModelInfo.voices], or both a
 *   voice and a speaker reference are set (upstream takes one).
 * @throws IllegalStateException at once if the model was loaded for another task ([ModelTask]).
 * @throws LlamaBroException.NotSupported from the flow if the model doesn't speak, as upstream reports it. There is no
 *   check up front: a model can speak with no predefined [ModelInfo.voices], from a speaker reference alone
 *   (`handle_tts_impl`).
 * @throws LlamaBroException.InvalidRequest from the flow if upstream refused the request, with its message (a setting
 *   the model doesn't take, a speaker reference it can't use), or the reference is missing or isn't WAV, MP3 or FLAC.
 * @throws LlamaBroException.ServerError from the flow if the speech that came back isn't 16-bit PCM WAV or holds no
 *   audio: the server's fault, not the caller's.
 */
@CheckResult
public fun Model.speak(text: String, configure: SpeechConfig.Builder.() -> Unit = {}): Flow<SpeechAudio> {
    val config = SpeechConfig(configure)
    requireTask<ModelTask.Generate>("speak", "ModelTask.Generate")
    requireVoice(config.voice)
    require(config.voice == null || config.speakerReference == null) {
        "a voice and a speaker reference can't be used together; set one"
    }
    val body = speechBody(text, config).toString()
    val attachments =
        listOfNotNull(config.speakerReference?.let { Media.attachment("speaker_ref", Media.CLIP_TYPE, it) })
    return flow {
        val wav = WavStream()
        requestBytes(Endpoint.Speech, body, attachments).collect { bytes ->
            wav.feed(bytes)?.let { emit(it) }
        }
        if (!wav.started) throw ErrorMapping.unreadable("speech", "it ended before any audio")
    }
}

/** The request upstream's speech route reads (`convert_speech_to_tts`): WAV streamed as it is made. */
private fun speechBody(text: String, config: SpeechConfig): JsonObject {
    val base =
        buildJsonObject {
            put("input", text)
            put("response_format", "wav")
            put("stream_format", "audio")
            config.voice?.let { put("voice", it) }
            config.speakerReferenceText?.let { put("speaker_ref_text", it) }
            config.language?.let { put("lang", it) }
            config.speed?.let { put("speed", it) }
            config.seed?.let { put("seed", it) }
            config.temperature?.let { put("temperature", it) }
            config.maxFrames?.let { put("max_tokens", it) }
        }
    return JsonMergePatch.applyExtra(base, config.extra, SpeechConfig.OWNED)
}
