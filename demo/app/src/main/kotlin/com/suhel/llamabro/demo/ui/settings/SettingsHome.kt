package com.suhel.llamabro.demo.ui.settings

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.suhel.llamabro.DeviceKind
import com.suhel.llamabro.demo.data.AppSettings
import com.suhel.llamabro.demo.data.KeepLoaded
import com.suhel.llamabro.demo.designsystem.components.GroupScope
import com.suhel.llamabro.demo.designsystem.components.GroupedList
import com.suhel.llamabro.demo.designsystem.components.ListRow
import com.suhel.llamabro.demo.designsystem.layout.Section
import com.suhel.llamabro.demo.models.Format
import com.suhel.llamabro.demo.models.LibraryModel
import com.suhel.llamabro.demo.models.Names
import com.suhel.llamabro.demo.ui.mode
import com.suhel.llamabro.hub.HfModel

/**
 * What the Settings page says under the rows whose pages hold one choice or two: what is chosen, never the token or the
 * instructions themselves, only whether there are any. Until that is read a row says what its page is about, which is
 * always true; the rows of pages with many choices always do.
 */
@Immutable
data class SettingsHomeState(
    val appearance: String = "Layout, theme and glass",
    val instructions: String = "Tell every chat about you",
    val defaultModel: String = "Which model new chats start with",
    val token: String = "For models that need one",
    val processor: String = "Where models run: NPU, GPU or CPU",
    val memory: String = "The model in memory, and when it's freed",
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
            val token = hasToken?.let { if (it) "A token is saved" else "No token saved" } ?: about.token
            if (settings == null) return about.copy(token = token)
            // whitespace is never sent to a model, so it isn't an instruction
            val instructed = settings.instructionsAbout.isNotBlank() || settings.instructionsStyle.isNotBlank()
            val missing = settings.chip.kind?.let { chips != null && it !in chips } ?: false
            return SettingsHomeState(
                appearance = Format.dotted(settings.layout.title, settings.theme.mode().name),
                instructions = if (instructed) "Set" else "Not set",
                defaultModel = settings.defaultModel?.let { pinned(it, onPhone) ?: about.defaultModel } ?: LAST_USED,
                token = token,
                processor = Format.dotted(settings.chip.title, NOT_ON_PHONE.takeIf { missing }),
                memory = settings.keepLoaded.summary,
            )
        }

        /** Null for a [key] that names no model: a new chat has none then. */
        private fun pinned(key: String, onPhone: List<LibraryModel>?): String? {
            val model = runCatching { HfModel.parse(key) }.getOrNull() ?: return null
            val missing = onPhone != null && onPhone.none { it.key == model }
            return Format.dotted(Names.of(model), NOT_ON_PHONE.takeIf { missing })
        }
    }
}

/** What a model or a chip that is chosen but isn't here says. */
internal const val NOT_ON_PHONE = "Not on this phone"

private val KeepLoaded.summary: String
    get() =
        when (this) {
            KeepLoaded.OneMinute -> "Freed a minute after you leave"
            KeepLoaded.FiveMinutes -> "Freed 5 minutes after you leave"
            KeepLoaded.UntilNeeded -> "Kept until Android needs the memory"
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
    fun GroupScope.page(title: String, subtitle: String, route: String) =
        row {
            // a model's name can be long: what is chosen is never cut
            ListRow(title, subtitle = subtitle, chevron = true, onClick = { onOpen(route) }, wrapSubtitle = true)
        }
    SettingsPage("Settings", onBack, Modifier.testTag("settings_home")) {
        Section("General") {
            GroupedList {
                page("Appearance", state.appearance, routes.appearance)
                page("Custom instructions", state.instructions, routes.instructions)
            }
        }
        Section("Models") {
            GroupedList {
                page("Default model", state.defaultModel, routes.defaultModel)
                page("Hugging Face token", state.token, routes.token)
                page("Inference", "Context, reply length and each model's values", routes.inference)
                page("Processor", state.processor, routes.processor)
                page("Memory", state.memory, routes.memory)
                page("Voice", "Voice mode and dictation", routes.voice)
            }
        }
        Section("App") {
            GroupedList { page("About", "Versions and licences", routes.about) }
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
