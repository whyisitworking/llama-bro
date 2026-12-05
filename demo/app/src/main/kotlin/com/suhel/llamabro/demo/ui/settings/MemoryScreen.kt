package com.suhel.llamabro.demo.ui.settings

import androidx.annotation.StringRes
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.suhel.llamabro.demo.R
import com.suhel.llamabro.demo.chat.InMemory
import com.suhel.llamabro.demo.data.KeepLoaded
import com.suhel.llamabro.demo.designsystem.components.Choice
import com.suhel.llamabro.demo.designsystem.components.ChoiceList
import com.suhel.llamabro.demo.designsystem.components.GroupedList
import com.suhel.llamabro.demo.designsystem.components.ListRow
import com.suhel.llamabro.demo.designsystem.components.Notice
import com.suhel.llamabro.demo.designsystem.components.RowAction
import com.suhel.llamabro.demo.designsystem.components.TextAction
import com.suhel.llamabro.demo.designsystem.layout.Section
import com.suhel.llamabro.demo.models.Format
import com.suhel.llamabro.demo.text.resolve
import com.suhel.llamabro.demo.text.uiText

@Composable
fun MemoryScreen(viewModel: SettingsViewModel, onBack: () -> Unit) {
    val settings by viewModel.state.collectAsStateWithLifecycle()
    val inMemory by viewModel.inMemory.collectAsStateWithLifecycle()
    val replying by viewModel.replying.collectAsStateWithLifecycle()
    MemoryContent(
        MemoryState(inMemory, replying, settings.keepLoaded),
        viewModel::unload,
        viewModel::setKeepLoaded,
        onBack,
    )
}

/** What Settings › Memory shows: the model in memory and whether a reply holds it, and how long it stays. */
data class MemoryState(val inMemory: InMemory?, val replying: Boolean, val keep: KeepLoaded)

/**
 * Settings › Memory (D59, D157): the model in memory now, with Unload, and how long it stays once the app is in the
 * background. Android's own request for memory frees it under every choice.
 */
@Composable
fun MemoryContent(state: MemoryState, onUnload: () -> Unit, onKeep: (KeepLoaded) -> Unit, onBack: () -> Unit) {
    SettingsPage(stringResource(R.string.settings_memory), onBack, Modifier.testTag("memory_settings")) {
        Section(stringResource(R.string.settings_in_memory_now)) {
            InMemoryList(state.inMemory, state.replying, onUnload)
        }
        Section(stringResource(R.string.settings_after_you_leave)) {
            ChoiceList(
                KeepLoaded.entries.map { Choice(it, stringResource(it.title), stringResource(it.subtitle)) },
                selected = state.keep,
                onSelect = onKeep,
            )
        }
    }
}

/**
 * The model in memory as a row with Unload at its end, or that nothing is loaded. While a reply is being written the
 * row says so instead of offering to unload: the reply is never cut off.
 */
@Composable
fun InMemoryList(inMemory: InMemory?, replying: Boolean, onUnload: () -> Unit) {
    if (inMemory == null) {
        Notice(stringResource(R.string.settings_nothing_loaded), Modifier.testTag("in_memory"))
    } else {
        GroupedList(Modifier.testTag("in_memory")) { row { InMemoryRow(inMemory, replying, onUnload) } }
    }
}

/** [InMemoryList]'s one row, for a list of a sheet's own. */
@Composable
internal fun InMemoryRow(inMemory: InMemory, replying: Boolean, onUnload: () -> Unit) {
    if (replying) {
        val subtitle = Format.dottedText(inMemory.detail, uiText(R.string.settings_writing_a_reply))
        ListRow(inMemory.name, subtitle = subtitle.resolve())
    } else {
        ListRow(
            inMemory.name,
            subtitle = inMemory.detail.resolve(),
            end = { RowAction(TextAction(stringResource(R.string.settings_unload), onUnload)) },
        )
    }
}

@get:StringRes
private val KeepLoaded.title: Int
    get() =
        when (this) {
            KeepLoaded.OneMinute -> R.string.settings_keep_one_minute
            KeepLoaded.FiveMinutes -> R.string.settings_keep_five_minutes
            KeepLoaded.UntilNeeded -> R.string.settings_keep_until_needed
        }

@get:StringRes
private val KeepLoaded.subtitle: Int
    get() =
        when (this) {
            KeepLoaded.OneMinute -> R.string.settings_keep_one_minute_about
            KeepLoaded.FiveMinutes -> R.string.settings_keep_five_minutes_about
            KeepLoaded.UntilNeeded -> R.string.settings_keep_until_needed_about
        }
