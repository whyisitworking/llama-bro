package com.suhel.llamabro.demo.designsystem.samples

import androidx.compose.runtime.Composable
import com.suhel.llamabro.demo.designsystem.components.Choice
import com.suhel.llamabro.demo.designsystem.components.ChoiceList
import com.suhel.llamabro.demo.designsystem.components.ConfirmInPlace
import com.suhel.llamabro.demo.designsystem.components.DemoIcons
import com.suhel.llamabro.demo.designsystem.components.GroupedList
import com.suhel.llamabro.demo.designsystem.components.ListRow
import com.suhel.llamabro.demo.designsystem.components.SheetFrame
import com.suhel.llamabro.demo.designsystem.components.SliderRow
import com.suhel.llamabro.demo.designsystem.components.SwitchRow
import com.suhel.llamabro.demo.designsystem.components.TextAction
import com.suhel.llamabro.demo.designsystem.components.TypedValue
import com.suhel.llamabro.demo.designsystem.components.ValueEntry
import com.suhel.llamabro.demo.designsystem.foundation.DemoSpacing
import com.suhel.llamabro.demo.designsystem.foundation.DemoTheme
import com.suhel.llamabro.demo.designsystem.layout.Section
import com.suhel.llamabro.demo.designsystem.layout.Stack
import java.util.Locale

private val SampleEntry = ValueEntry("0 to 2", { TypedValue.Refused("Type a number from 0 to 2.") }, {})

/** Settings as a grouped list, an action as a group of one, a selectable list, sliders: every use of [ListRow]. */
@Composable
internal fun RowsSamples() {
    SampleFrame {
        Stack(DemoSpacing.section) {
            Section("Settings") {
                GroupedList {
                    row { ListRow("Appearance", subtitle = "Layout and theme", chevron = true, onClick = {}) }
                    row {
                        ListRow(
                            "Default model",
                            subtitle = "Which model new chats start with",
                            chevron = true,
                            onClick = {},
                        )
                    }
                    row { ListRow("About", subtitle = "Versions and licences", chevron = true, onClick = {}) }
                }
            }
            Section("About") {
                GroupedList {
                    row { ListRow("Version", trailing = "1.0") }
                    row { ListRow("llama.cpp", trailing = "b12653") }
                }
            }
            GroupedList {
                row { ListRow("Get more models", leading = DemoIcons.Plus, chevron = true, onClick = {}) }
            }
            Section("Sampling") {
                GroupedList {
                    row {
                        SliderRow(
                            "Temperature",
                            1f,
                            { "%.2f".format(Locale.ROOT, it) },
                            0f..2f,
                            steps = 39,
                            onValueChange = {},
                            detail = "Higher is more random and creative; lower is more focused",
                            entry = SampleEntry,
                        )
                    }
                    row {
                        SliderRow(
                            "Top K",
                            40f,
                            { it.toInt().toString() },
                            1f..100f,
                            steps = 98,
                            onValueChange = {},
                            detail = "Picks from this many of the likeliest words",
                            note = "Changed for this chat",
                            onReset = {},
                            entry = SampleEntry,
                        )
                    }
                }
            }
        }
    }
}

/**
 * A menu on a sheet: the group is the canvas on the sheet's surface, a check on the chosen row, no dead space; and a
 * setting that is on or off, with its caveat and without.
 */
@Composable
internal fun RowsSheetSamples() {
    SampleFrame {
        SheetFrame {
            Section("Think before answering") {
                ChoiceList(
                    listOf(
                        Choice(0, "Off", "Answers straight away"),
                        Choice(1, "Quick", "A short think first"),
                        Choice(2, "Deep", "Takes as long as it needs"),
                        Choice(3, "Longer", "Not on this phone", enabled = false),
                    ),
                    selected = 0,
                    onSelect = {},
                )
            }
            Section("Delete in place") {
                GroupedList {
                    row {
                        ConfirmInPlace(
                            asking = true,
                            question = "Delete this chat?",
                            confirm = TextAction("Delete") {},
                            onCancel = {},
                            detail = "Its messages go with it.",
                        ) { ListRow("Plant care") }
                    }
                }
            }
            GroupedList {
                row {
                    SwitchRow(
                        "Sees images",
                        checked = true,
                        onCheckedChange = {},
                        subtitle = "Only models tagged as seeing pictures. Untagged ones are left out.",
                    )
                }
                row { SwitchRow("Sees images", checked = false, onCheckedChange = {}) }
            }
        }
    }
}

@LightDarkPreviews
@Composable
private fun RowsSamplesPreview() = DemoTheme { RowsSamples() }

@LightDarkPreviews
@Composable
private fun RowsSheetSamplesPreview() = DemoTheme { RowsSheetSamples() }
