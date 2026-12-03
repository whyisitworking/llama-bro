package com.suhel.llamabro.demo.data

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey

/** Settings › Voice as stored (D100, D140), held in the app's settings as [AppSettings.voice]. */
data class VoicePrefs(
    /** Voice mode's voice: its name, or null for the model's first. */
    val name: String? = null,
    /** Voice mode captions what the person says (D99, D100); it then loads the model with two slots. */
    val captionYou: Boolean = true,
    /** The language dictation listens for (D140), an ISO 639-1 code; null lets the model tell. */
    val dictationLanguage: String? = null,
)

/** Settings › Voice's choices, each a single edit of the app's settings [store] ([SettingsRepository.voice]). */
class VoiceSettings(private val store: DataStore<Preferences>) {
    suspend fun setVoice(voice: String?) {
        store.edit { if (voice == null) it.remove(VOICE) else it[VOICE] = voice }
    }

    suspend fun setCaptionYou(caption: Boolean) {
        store.edit { it[CAPTION_YOU] = caption }
    }

    suspend fun setDictationLanguage(language: String?) {
        store.edit { if (language == null) it.remove(DICTATION_LANGUAGE) else it[DICTATION_LANGUAGE] = language }
    }

    internal companion object {
        // retired, never reuse with another type: "voice_turns" (string), "interrupt_by_talking" (boolean) (D191),
        // "seen_mic_hint" (boolean) (D243).
        // Phones that stored them keep a few bytes nothing reads; a later booleanPreferencesKey("voice_turns") would
        // throw ClassCastException on them.
        private val VOICE = stringPreferencesKey("voice")
        private val CAPTION_YOU = booleanPreferencesKey("caption_you")
        private val DICTATION_LANGUAGE = stringPreferencesKey("dictation_language")

        /** Settings › Voice as [p] stores it. */
        fun prefsOf(p: Preferences): VoicePrefs =
            VoicePrefs(
                name = p[VOICE],
                captionYou = p[CAPTION_YOU] ?: true,
                dictationLanguage = p[DICTATION_LANGUAGE],
            )
    }
}
