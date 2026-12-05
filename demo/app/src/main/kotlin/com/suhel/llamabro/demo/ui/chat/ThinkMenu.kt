package com.suhel.llamabro.demo.ui.chat

import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import com.suhel.llamabro.demo.R
import com.suhel.llamabro.demo.chat.Think
import com.suhel.llamabro.demo.designsystem.components.Choice
import com.suhel.llamabro.demo.designsystem.components.DividerInset
import com.suhel.llamabro.demo.designsystem.components.choices
import com.suhel.llamabro.demo.designsystem.patterns.chat.ThinkLevel
import com.suhel.llamabro.demo.designsystem.patterns.sheets.ChoiceBody
import com.suhel.llamabro.demo.designsystem.patterns.sheets.ChoiceSheet
import com.suhel.llamabro.demo.designsystem.patterns.sheets.SheetSections

/** The four ways to think (demo design §4.4): a sheet of rows, the current one ticked. */
@Composable
fun ThinkMenu(current: ThinkLevel, onPick: (ThinkLevel) -> Unit, onDismiss: () -> Unit) {
    val choices = thinkChoices()
    ChoiceSheet(
        stringResource(R.string.chat_think_title),
        onDismiss,
    ) { thinkLevels(choices, current, onPick, onDismiss) }
}

/** The sheet's contents, without the window: a row per level, then closes. */
@Composable
fun ColumnScope.ThinkMenuContent(current: ThinkLevel, onPick: (ThinkLevel) -> Unit, onDone: () -> Unit) {
    val choices = thinkChoices()
    ChoiceBody(stringResource(R.string.chat_think_title)) { thinkLevels(choices, current, onPick, onDone) }
}

private fun SheetSections.thinkLevels(
    choices: List<Choice<ThinkLevel>>,
    current: ThinkLevel,
    onPick: (ThinkLevel) -> Unit,
    onDone: () -> Unit,
) = list(inset = DividerInset.Choice) {
    choices(choices, current) {
        onPick(it)
        onDone()
    }
}

/** A row per level, in the phone's language. */
@Composable
private fun thinkChoices(): List<Choice<ThinkLevel>> =
    ThinkLevel.entries.map { Choice(it, stringResource(it.title()), stringResource(it.hint())) }

private fun ThinkLevel.title() =
    when (this) {
        ThinkLevel.Off -> R.string.common_off
        ThinkLevel.Quick -> R.string.chat_think_quick
        ThinkLevel.Balanced -> R.string.chat_think_balanced
        ThinkLevel.Deep -> R.string.chat_think_deep
    }

private fun ThinkLevel.hint() =
    when (this) {
        ThinkLevel.Off -> R.string.chat_think_off_hint
        ThinkLevel.Quick -> R.string.chat_think_quick_hint
        ThinkLevel.Balanced -> R.string.common_thinks_it_through
        ThinkLevel.Deep -> R.string.chat_think_deep_hint
    }

/**
 * The engine's level as the design system draws it; each `when` fails to compile when an entry is added to one enum.
 */
internal fun Think.level(): ThinkLevel =
    when (this) {
        Think.Off -> ThinkLevel.Off
        Think.Quick -> ThinkLevel.Quick
        Think.Balanced -> ThinkLevel.Balanced
        Think.Deep -> ThinkLevel.Deep
    }

internal fun ThinkLevel.think(): Think =
    when (this) {
        ThinkLevel.Off -> Think.Off
        ThinkLevel.Quick -> Think.Quick
        ThinkLevel.Balanced -> Think.Balanced
        ThinkLevel.Deep -> Think.Deep
    }
