package com.suhel.llamabro.demo.ui.settings

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.suhel.llamabro.demo.R
import com.suhel.llamabro.demo.designsystem.components.Choice
import com.suhel.llamabro.demo.designsystem.components.ChoiceChips
import com.suhel.llamabro.demo.designsystem.components.ChoiceList
import com.suhel.llamabro.demo.designsystem.components.GroupedList
import com.suhel.llamabro.demo.designsystem.components.Notice
import com.suhel.llamabro.demo.designsystem.components.PageIntro
import com.suhel.llamabro.demo.designsystem.components.SectionNote
import com.suhel.llamabro.demo.designsystem.components.SegmentedButton
import com.suhel.llamabro.demo.designsystem.components.SwitchRow
import com.suhel.llamabro.demo.designsystem.layout.Section
import java.util.Locale

/**
 * What Settings › Voice shows (D100, D140): the voices to choose from, the one chosen, whether the person is
 * captioned, the language dictation listens for (null: the model tells), and the phone's own language, offered as the
 * one choice.
 */
data class VoiceSettingsState(
    val voices: List<String>,
    val voice: String?,
    val captionYou: Boolean,
    val dictationLanguage: String? = null,
    val phoneLanguage: PhoneLanguage,
)

/** A language as dictation is told it ([code], ISO 639-1) and as its row names it. */
data class PhoneLanguage(val code: String, val name: String) {
    companion object {
        /** [code] named in its own language, e.g. "Français" for "fr". */
        fun of(code: String): PhoneLanguage {
            val locale = Locale.forLanguageTag(code)
            return PhoneLanguage(code, locale.getDisplayLanguage(locale).replaceFirstChar { it.uppercase(locale) })
        }
    }
}

@Composable
fun VoiceScreen(viewModel: SettingsViewModel, onBack: () -> Unit) {
    val settings by viewModel.state.collectAsStateWithLifecycle()
    val voices by viewModel.voices.collectAsStateWithLifecycle()
    VoiceContent(
        VoiceSettingsState(
            voices,
            settings.voice.name,
            settings.voice.captionYou,
            settings.voice.dictationLanguage,
            viewModel.phoneLanguage,
        ),
        onVoice = viewModel::setVoice,
        onCaption = viewModel::setCaptionYou,
        onDictationLanguage = viewModel::setDictationLanguage,
        onBack = onBack,
    )
}

/**
 * Settings › Voice (demo design §4.8, D100): the voice a model that talks speaks with (its first unless another is
 * chosen; a model without the chosen one speaks with its first), and whether voice mode captions what the person
 * says, which loads the model with a second slot; then dictation's language, which belongs to the message bar. What
 * talking does (D191) opens the page. One level of sections, each a label over a card (D217, D223).
 */
@Composable
fun VoiceContent(
    state: VoiceSettingsState,
    onVoice: (String) -> Unit,
    onCaption: (Boolean) -> Unit,
    onBack: () -> Unit,
    onDictationLanguage: (String?) -> Unit = {},
) {
    SettingsPage(stringResource(R.string.settings_voice), onBack, Modifier.testTag("voice_settings")) {
        PageIntro(
            stringResource(R.string.settings_voice_intro),
            detail = stringResource(R.string.settings_voice_intro_detail),
        )
        Section(stringResource(R.string.settings_reply_voice)) { ReplyVoice(state, onVoice) }
        Section(stringResource(R.string.settings_captions)) {
            GroupedList {
                row {
                    SwitchRow(
                        stringResource(R.string.settings_caption_you),
                        checked = state.captionYou,
                        onCheckedChange = onCaption,
                        subtitle = stringResource(R.string.settings_caption_you_about),
                    )
                }
            }
            SectionNote(stringResource(R.string.settings_caption_note))
        }
        Section(stringResource(R.string.settings_dictation)) {
            // one chosen before the phone's language changed stays, shown as chosen, until another is picked
            val other = state.dictationLanguage?.takeIf { it != state.phoneLanguage.code }
            ChoiceList(
                listOfNotNull(
                    Choice<String?>(
                        null,
                        stringResource(R.string.common_automatic),
                        stringResource(R.string.settings_dictation_automatic_about),
                    ),
                    Choice(
                        state.phoneLanguage.code,
                        state.phoneLanguage.name,
                        stringResource(R.string.settings_phone_language),
                    ),
                    other?.let { Choice(it, PhoneLanguage.of(it).name) },
                ),
                selected = state.dictationLanguage,
                onSelect = onDictationLanguage,
            )
            SectionNote(stringResource(R.string.settings_dictation_note))
        }
    }
}

/** The voices to choose from; until a model that speaks has loaded there are none, and a line says how to get them. */
@Composable
private fun ReplyVoice(state: VoiceSettingsState, onVoice: (String) -> Unit) {
    if (state.voices.isEmpty()) {
        Notice(stringResource(R.string.settings_no_voices))
        return
    }
    val names = state.voices.map { it.replaceFirstChar { first -> first.uppercase() } }
    val chosen = state.voices.indexOf(state.voice).coerceAtLeast(0)
    val choose = { index: Int -> onVoice(state.voices[index]) }
    if (names.size in SEGMENTS) {
        SegmentedButton(names, chosen, choose, Modifier.fillMaxWidth())
    } else {
        ChoiceChips(names, chosen, choose)
    }
    SectionNote(stringResource(R.string.settings_voice_fallback))
}

/** How many short names one bar holds (docs/design/design-system.md, rule 9). */
private val SEGMENTS = 2..4
