package com.suhel.llamabro.demo.ui.settings

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.lifecycle.compose.collectAsStateWithLifecycle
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
    SettingsPage("Memory", onBack, Modifier.testTag("memory_settings")) {
        Section("In memory now") { InMemoryList(state.inMemory, state.replying, onUnload) }
        Section("After you leave the app") {
            ChoiceList(
                KeepLoaded.entries.map { Choice(it, it.title, it.subtitle) },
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
        Notice("Nothing loaded. A model loads when you send a message.", Modifier.testTag("in_memory"))
    } else {
        GroupedList(Modifier.testTag("in_memory")) { row { InMemoryRow(inMemory, replying, onUnload) } }
    }
}

/** [InMemoryList]'s one row, for a list of a sheet's own. */
@Composable
internal fun InMemoryRow(inMemory: InMemory, replying: Boolean, onUnload: () -> Unit) {
    if (replying) {
        ListRow(inMemory.name, subtitle = Format.dotted(inMemory.detail, "writing a reply"))
    } else {
        ListRow(inMemory.name, subtitle = inMemory.detail, end = { RowAction(TextAction("Unload", onUnload)) })
    }
}

private val KeepLoaded.title: String
    get() =
        when (this) {
            KeepLoaded.OneMinute -> "Free it after a minute"
            KeepLoaded.FiveMinutes -> "Free it after 5 minutes"
            KeepLoaded.UntilNeeded -> "Keep it until Android needs the memory"
        }

private val KeepLoaded.subtitle: String
    get() =
        when (this) {
            KeepLoaded.OneMinute -> "A quick look at another app keeps it ready"
            KeepLoaded.FiveMinutes -> "Ready for longer; other apps have less room"
            KeepLoaded.UntilNeeded -> "Ready when you're back, unless Android closed the app"
        }
