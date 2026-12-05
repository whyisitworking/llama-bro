package com.suhel.llamabro.demo.ui.chat

import android.content.res.Resources
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import com.suhel.llamabro.demo.R
import com.suhel.llamabro.demo.chat.InMemory
import com.suhel.llamabro.demo.designsystem.components.DemoDialog
import com.suhel.llamabro.demo.designsystem.components.DemoIcons
import com.suhel.llamabro.demo.designsystem.components.DividerInset
import com.suhel.llamabro.demo.designsystem.components.ListRow
import com.suhel.llamabro.demo.designsystem.patterns.models.ModelRow
import com.suhel.llamabro.demo.designsystem.patterns.sheets.ChoiceBody
import com.suhel.llamabro.demo.designsystem.patterns.sheets.ChoiceSheet
import com.suhel.llamabro.demo.designsystem.patterns.sheets.SheetSections
import com.suhel.llamabro.demo.models.DeviceFacts
import com.suhel.llamabro.demo.models.FitLabel
import com.suhel.llamabro.demo.models.Fits
import com.suhel.llamabro.demo.models.LibraryModel
import com.suhel.llamabro.demo.text.UiText
import com.suhel.llamabro.demo.text.resolve
import com.suhel.llamabro.demo.text.uiText
import com.suhel.llamabro.demo.ui.models.ModelEntry
import com.suhel.llamabro.demo.ui.models.capabilities
import com.suhel.llamabro.demo.ui.models.level
import com.suhel.llamabro.demo.ui.models.text
import com.suhel.llamabro.demo.ui.settings.InMemoryRow
import com.suhel.llamabro.hub.HfModel

/**
 * "On this phone": the library as the one model row (models-page design §7), its state word a radio mark on the model
 * this chat uses and "Default" on the one new chats use, the fit as a symbol; tap a row to switch, long-press it to use
 * it for new chats, its info action (under the fit symbol) to open its card; "Get more models" at the bottom.
 */
@Composable
fun ModelSwitcherSheet(
    library: List<LibraryModel>,
    current: HfModel?,
    facts: DeviceFacts,
    onSwitch: (HfModel) -> Unit,
    onUseForNewChats: (HfModel) -> Unit,
    onInfo: (HfModel) -> Unit,
    onGetMore: () -> Unit,
    onDismiss: () -> Unit,
    memory: SheetMemory = SheetMemory(),
    sampling: SheetSampling? = null,
) {
    var pressed by remember { mutableStateOf<HfModel?>(null) }
    val resources = LocalResources.current
    ChoiceSheet(stringResource(R.string.common_models), onDismiss) {
        val choosing = Choosing(library, current, facts, pressed) { pressed = it }
        switcher(resources, choosing, onSwitch, onUseForNewChats, onInfo, onGetMore, onDismiss, memory, sampling)
    }
}

/**
 * The chat's sampling row (D60): how many values the chat changed, opening its sheet. A chat with no message yet has
 * no row: its values would have no chat to belong to.
 */
data class SheetSampling(val changed: Int, val onOpen: () -> Unit)

/** The model in memory for the sheet's "In memory" row, and Unload (D59); nothing loaded shows no row. */
data class SheetMemory(val inMemory: InMemory? = null, val replying: Boolean = false, val onUnload: () -> Unit = {})

/** The sheet's contents, without the window. */
@Composable
fun ColumnScope.ModelSwitcherContent(
    library: List<LibraryModel>,
    current: HfModel?,
    facts: DeviceFacts,
    onSwitch: (HfModel) -> Unit,
    onUseForNewChats: (HfModel) -> Unit,
    onInfo: (HfModel) -> Unit,
    onGetMore: () -> Unit,
    onDone: () -> Unit,
    memory: SheetMemory = SheetMemory(),
    sampling: SheetSampling? = null,
) {
    var pressed by remember { mutableStateOf<HfModel?>(null) }
    val resources = LocalResources.current
    ChoiceBody(stringResource(R.string.common_models)) {
        val choosing = Choosing(library, current, facts, pressed) { pressed = it }
        switcher(resources, choosing, onSwitch, onUseForNewChats, onInfo, onGetMore, onDone, memory, sampling)
    }
}

/** The models to choose from, the chat's [current] one, and the one [pressed] long, which offers to be the default. */
private class Choosing(
    val library: List<LibraryModel>,
    val current: HfModel?,
    val facts: DeviceFacts,
    val pressed: HfModel?,
    val onPressed: (HfModel?) -> Unit,
)

@Suppress("LongParameterList") // the sheet's own, passed on
private fun SheetSections.switcher(
    resources: Resources,
    choosing: Choosing,
    onSwitch: (HfModel) -> Unit,
    onUseForNewChats: (HfModel) -> Unit,
    onInfo: (HfModel) -> Unit,
    onGetMore: () -> Unit,
    onDone: () -> Unit,
    memory: SheetMemory,
    sampling: SheetSampling?,
) {
    choosing.pressed?.let { key ->
        // a long-press offers what it does, in words, before it does it
        list(key = "use_for_new_chats") {
            row {
                ListRow(stringResource(R.string.common_use_for_new_chats), onClick = {
                    onUseForNewChats(key)
                    choosing.onPressed(null)
                })
            }
        }
    }
    list(resources.getString(R.string.common_on_this_phone), DividerInset.Choice, tag = "switcher") {
        for (model in choosing.library) {
            row(model.key) {
                SwitcherRow(
                    model,
                    current = model.key == choosing.current,
                    // the one fit formula the page's row and the card use
                    fit = Fits.quick(model, choosing.facts).label,
                    onClick = {
                        if (model.key != choosing.current) onSwitch(model.key) // the same model: nothing to switch
                        onDone()
                    },
                    onLongClick = { choosing.onPressed(model.key) },
                    onInfo = { onInfo(model.key) },
                )
            }
        }
    }
    sampling?.let { own ->
        list(resources.getString(R.string.chat_this_chat), tag = "chat_sampling_row") {
            row {
                ListRow(
                    stringResource(R.string.chat_inference),
                    subtitle =
                        if (own.changed == 0) {
                            stringResource(R.string.chat_model_values)
                        } else {
                            pluralStringResource(R.plurals.chat_values_changed, own.changed, own.changed)
                        },
                    chevron = true,
                    onClick = own.onOpen,
                )
            }
        }
    }
    memory.inMemory?.let { loaded ->
        list(resources.getString(R.string.chat_in_memory), tag = "in_memory") {
            row { InMemoryRow(loaded, memory.replying, memory.onUnload) }
        }
    }
    list(key = "get_more") {
        row {
            ListRow(stringResource(R.string.chat_get_more_models), leading = DemoIcons.Plus, chevron = true, onClick = {
                onGetMore()
                onDone()
            })
        }
    }
}

/**
 * One model of the switcher as the one model row: the Models page's lines (maker and size, capabilities), a radio mark
 * on this chat's model, "Default" as line 2's small mark, the fit as its symbol only (its words are in the card).
 */
@Composable
private fun SwitcherRow(
    model: LibraryModel,
    current: Boolean,
    fit: FitLabel,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    onInfo: () -> Unit,
) {
    val entry = ModelEntry.of(model)
    ModelRow(
        name = entry.name,
        fit = fit.level(),
        fitDescription = fit.text().resolve(),
        maker = entry.maker,
        size = entry.size?.text()?.resolve(),
        // the mark before the name says which is the chat's
        state = stringResource(R.string.common_default).takeIf { model.isDefault },
        capabilities = capabilities(entry).map { (icon, words) -> icon to words.resolve() },
        // no "Used today" (D123): the less text, the better
        downloads = null,
        onClick = onClick,
        onLongClick = onLongClick,
        onInfo = onInfo,
        selected = current,
    )
}

/**
 * The switcher's question when the chat would move off the model being served (docs/design/server.md §3): the
 * switch would wait for serving to end, so the person chooses. Stop serving ends it and switches; Cancel keeps both
 * as they are.
 */
@Composable
fun StopServingDialog(served: String, other: String, onStop: () -> Unit, onCancel: () -> Unit) {
    DemoDialog(
        stopServingTitle(served, other).resolve(),
        stringResource(R.string.chat_stop_serving_text),
        confirmLabel = stringResource(R.string.common_stop_serving),
        onConfirm = onStop,
        onDismiss = onCancel,
        cancellable = true,
    )
}

internal fun stopServingTitle(served: String, other: String): UiText =
    uiText(R.string.chat_stop_serving_title, served, other)
