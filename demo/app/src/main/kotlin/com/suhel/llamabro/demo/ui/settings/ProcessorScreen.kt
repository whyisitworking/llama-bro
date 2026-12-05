package com.suhel.llamabro.demo.ui.settings

import androidx.annotation.StringRes
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.suhel.llamabro.DeviceKind
import com.suhel.llamabro.demo.R
import com.suhel.llamabro.demo.data.ChipChoice
import com.suhel.llamabro.demo.designsystem.components.Choice
import com.suhel.llamabro.demo.designsystem.components.ChoiceList
import com.suhel.llamabro.demo.designsystem.components.SectionNote
import com.suhel.llamabro.demo.designsystem.layout.Section
import com.suhel.llamabro.demo.runtime.label
import com.suhel.llamabro.demo.text.UiText
import com.suhel.llamabro.demo.text.asUiText
import com.suhel.llamabro.demo.text.resolve
import com.suhel.llamabro.demo.text.uiText

@Composable
fun ProcessorScreen(viewModel: SettingsViewModel, onBack: () -> Unit) {
    val settings by viewModel.state.collectAsStateWithLifecycle()
    val chips by viewModel.chips.collectAsStateWithLifecycle()
    val runsOn by viewModel.runsOn.collectAsStateWithLifecycle()
    ProcessorContent(ProcessorState(settings.chip, chips, runsOn), viewModel::setChip, onBack)
}

/**
 * What Settings › Processor shows: the chip chosen and the kinds this phone has ([chips]), and the line under it
 * ([runsOn], D72): that the chip chosen isn't on this phone, where the model runs when that isn't the chip chosen, or
 * when a model loaded for an earlier choice moves.
 */
data class ProcessorState(val chip: ChipChoice, val chips: Set<DeviceKind>, val runsOn: UiText?)

/** Settings › Processor (D157, amending D72): where the models run, NPU, GPU or CPU, for every chat. */
@Composable
fun ProcessorContent(state: ProcessorState, onChip: (ChipChoice) -> Unit, onBack: () -> Unit) {
    SettingsPage(stringResource(R.string.settings_processor), onBack, Modifier.testTag("processor_settings")) {
        Section(stringResource(R.string.settings_runs_on)) { RunsOn(state, onChip) }
    }
}

/**
 * The chip choice (D72): Automatic or a chip, a chip this phone lacks off and marked so. One chosen before
 * stays marked as chosen, and another can be picked. Then the line that says what runs ([ProcessorState.runsOn]), and
 * that a change reloads the model.
 */
@Composable
private fun RunsOn(state: ProcessorState, onChip: (ChipChoice) -> Unit) {
    ChoiceList(
        ChipChoice.entries.map { choice ->
            val here = choice.kind == null || choice.kind in state.chips
            val subtitle = if (here) uiText(choice.subtitle) else NOT_ON_PHONE
            Choice(choice, choice.title.resolve(), subtitle.resolve(), enabled = here)
        },
        selected = state.chip,
        onSelect = onChip,
        modifier = Modifier.testTag("runs_on"),
    )
    state.runsOn?.let { SectionNote(it.resolve(), Modifier.testTag("runs_on_line")) }
    SectionNote(stringResource(R.string.settings_reload_note))
}

/** Said under the choice while the chip chosen is one this phone lacks, unless a model loaded for it says more. */
internal fun missingChipLine(chosen: DeviceKind): UiText = uiText(R.string.runs_on_missing_chip, chosen.label)

internal val ChipChoice.title: UiText get() = kind?.label?.asUiText() ?: uiText(R.string.common_automatic)

@get:StringRes
private val ChipChoice.subtitle: Int
    get() =
        when (this) {
            ChipChoice.Automatic -> R.string.settings_chip_automatic_about
            ChipChoice.Npu -> R.string.settings_chip_npu_about
            ChipChoice.Gpu -> R.string.settings_chip_gpu_about
            ChipChoice.Cpu -> R.string.settings_chip_cpu_about
        }
