package com.suhel.llamabro.demo.ui.settings

import androidx.annotation.StringRes
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.suhel.llamabro.DeviceKind
import com.suhel.llamabro.demo.R
import com.suhel.llamabro.demo.data.AppSettings
import com.suhel.llamabro.demo.data.KeepLoaded
import com.suhel.llamabro.demo.designsystem.components.GroupScope
import com.suhel.llamabro.demo.designsystem.components.GroupedList
import com.suhel.llamabro.demo.designsystem.components.ListRow
import com.suhel.llamabro.demo.designsystem.layout.Section
import com.suhel.llamabro.demo.models.Format
import com.suhel.llamabro.demo.models.LibraryModel
import com.suhel.llamabro.demo.models.Names
import com.suhel.llamabro.demo.text.UiText
import com.suhel.llamabro.demo.text.asUiText
import com.suhel.llamabro.demo.text.resolve
import com.suhel.llamabro.demo.text.uiText
import com.suhel.llamabro.demo.ui.mode
import com.suhel.llamabro.hub.HfModel

/**
 * What the Settings page says under the rows whose pages hold one choice or two: what is chosen, never the token or the
 * instructions themselves, only whether there are any. Until that is read a row says what its page is about, which is
 * always true; the rows of pages with many choices always do.
 */
@Immutable
data class SettingsHomeState(
    val appearance: UiText = uiText(R.string.settings_appearance_about),
    val instructions: UiText = uiText(R.string.settings_instructions_about),
    val defaultModel: UiText = uiText(R.string.settings_default_model_about),
    val token: UiText = uiText(R.string.settings_token_about),
    val processor: UiText = uiText(R.string.settings_processor_about),
    val memory: UiText = uiText(R.string.settings_memory_about),
) {
    companion object {
        /**
         * The rows for [settings], the chat models [onPhone], the phone's kinds of chip ([chips]) and whether there is
         * a token ([hasToken]). Each is null until it is read, and holds back only what depends on it.
         */
        fun of(
            settings: AppSettings?,
            onPhone: List<LibraryModel>?,
            chips: Set<DeviceKind>?,
            hasToken: Boolean?,
        ): SettingsHomeState {
            val about = SettingsHomeState()
            val token =
                hasToken?.let {
                    uiText(if (it) R.string.common_a_token_is_saved else R.string.settings_no_token_saved)
                } ?: about.token
            if (settings == null) return about.copy(token = token)
            // whitespace is never sent to a model, so it isn't an instruction
            val instructed = settings.instructionsAbout.isNotBlank() || settings.instructionsStyle.isNotBlank()
            val missing = settings.chip.kind?.let { chips != null && it !in chips } ?: false
            return SettingsHomeState(
                appearance = Format.dottedText(uiText(settings.layout.title), uiText(settings.theme.mode().title)),
                instructions = uiText(if (instructed) R.string.settings_set else R.string.settings_not_set),
                defaultModel =
                    settings.defaultModel?.let { pinned(it, onPhone) ?: about.defaultModel }
                        ?: uiText(R.string.settings_last_used),
                token = token,
                processor = Format.dottedText(settings.chip.title, NOT_ON_PHONE.takeIf { missing }),
                memory = uiText(settings.keepLoaded.summary),
            )
        }

        /** Null for a [key] that names no model: a new chat has none then. */
        private fun pinned(key: String, onPhone: List<LibraryModel>?): UiText? {
            val model = runCatching { HfModel.parse(key) }.getOrNull() ?: return null
            val missing = onPhone != null && onPhone.none { it.key == model }
            return Format.dottedText(Names.of(model).asUiText(), NOT_ON_PHONE.takeIf { missing })
        }
    }
}

/** What a model or a chip that is chosen but isn't here says. */
internal val NOT_ON_PHONE: UiText = uiText(R.string.settings_not_on_this_phone)

@get:StringRes
private val KeepLoaded.summary: Int
    get() =
        when (this) {
            KeepLoaded.OneMinute -> R.string.settings_freed_after_a_minute
            KeepLoaded.FiveMinutes -> R.string.settings_freed_after_five_minutes
            KeepLoaded.UntilNeeded -> R.string.settings_kept_until_needed
        }

@Composable
fun SettingsHomeScreen(
    viewModel: SettingsViewModel,
    onBack: () -> Unit,
    onOpen: (String) -> Unit,
    routes: SettingsRoutes,
) {
    val state by viewModel.home.collectAsStateWithLifecycle()
    SettingsHome(state, onBack, onOpen, routes)
}

/** Settings home: the areas in groups, each row saying what is chosen and opening its page (demo design §4.5). */
@Composable
fun SettingsHome(state: SettingsHomeState, onBack: () -> Unit, onOpen: (String) -> Unit, routes: SettingsRoutes) {
    fun GroupScope.page(
        @StringRes title: Int,
        subtitle: UiText,
        route: String,
    ) = row {
        // a model's name can be long: what is chosen is never cut
        ListRow(
            stringResource(title),
            subtitle = subtitle.resolve(),
            chevron = true,
            onClick = { onOpen(route) },
            wrapSubtitle = true,
        )
    }
    SettingsPage(stringResource(R.string.common_settings), onBack, Modifier.testTag("settings_home")) {
        Section(stringResource(R.string.settings_general)) {
            GroupedList {
                page(R.string.settings_appearance, state.appearance, routes.appearance)
                page(R.string.settings_custom_instructions, state.instructions, routes.instructions)
            }
        }
        Section(stringResource(R.string.common_models)) {
            GroupedList {
                page(R.string.settings_default_model, state.defaultModel, routes.defaultModel)
                page(R.string.settings_hugging_face_token, state.token, routes.token)
                page(R.string.settings_inference, uiText(R.string.settings_inference_about), routes.inference)
                page(R.string.settings_processor, state.processor, routes.processor)
                page(R.string.settings_memory, state.memory, routes.memory)
                page(R.string.settings_voice, uiText(R.string.settings_voice_about), routes.voice)
            }
        }
        Section(stringResource(R.string.settings_app)) {
            GroupedList { page(R.string.settings_about, uiText(R.string.settings_about_about), routes.about) }
        }
    }
}

/** The routes settings rows open (the shell owns the real ones). */
data class SettingsRoutes(
    val appearance: String,
    val instructions: String,
    val defaultModel: String,
    val token: String,
    val inference: String,
    val processor: String,
    val memory: String,
    val voice: String,
    val about: String,
)
