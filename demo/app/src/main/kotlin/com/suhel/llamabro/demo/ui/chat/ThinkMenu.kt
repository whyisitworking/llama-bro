package com.suhel.llamabro.demo.ui.chat

import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.runtime.Composable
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
    ChoiceSheet(THINK_TITLE, onDismiss) { thinkLevels(current, onPick, onDismiss) }
}

/** The sheet's contents, without the window: a row per level, then closes. */
@Composable
fun ColumnScope.ThinkMenuContent(current: ThinkLevel, onPick: (ThinkLevel) -> Unit, onDone: () -> Unit) =
    ChoiceBody(THINK_TITLE) { thinkLevels(current, onPick, onDone) }

private fun SheetSections.thinkLevels(current: ThinkLevel, onPick: (ThinkLevel) -> Unit, onDone: () -> Unit) =
    list(inset = DividerInset.Choice) {
        choices(ThinkLevel.entries.map { Choice(it, it.title(), it.hint()) }, current) {
            onPick(it)
            onDone()
        }
    }

private const val THINK_TITLE = "Think before answering"

private fun ThinkLevel.title() =
    when (this) {
        ThinkLevel.Off -> "Off"
        ThinkLevel.Quick -> "Quick"
        ThinkLevel.Balanced -> "Balanced"
        ThinkLevel.Deep -> "Deep"
    }

private fun ThinkLevel.hint() =
    when (this) {
        ThinkLevel.Off -> "Answers straight away"
        ThinkLevel.Quick -> "A short think first"
        ThinkLevel.Balanced -> "Thinks it through"
        ThinkLevel.Deep -> "Takes as long as it needs"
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
