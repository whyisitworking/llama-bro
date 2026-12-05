package com.suhel.llamabro.demo.designsystem.patterns.sheets

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.key
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Dp
import com.suhel.llamabro.demo.designsystem.R
import com.suhel.llamabro.demo.designsystem.components.AskInPlace
import com.suhel.llamabro.demo.designsystem.components.ChoiceChips
import com.suhel.llamabro.demo.designsystem.components.DemoSheet
import com.suhel.llamabro.demo.designsystem.components.DemoSheetState
import com.suhel.llamabro.demo.designsystem.components.DividerInset
import com.suhel.llamabro.demo.designsystem.components.GroupScope
import com.suhel.llamabro.demo.designsystem.components.GroupedList
import com.suhel.llamabro.demo.designsystem.components.LinkUnder
import com.suhel.llamabro.demo.designsystem.components.ListRow
import com.suhel.llamabro.demo.designsystem.components.ListRowTitle
import com.suhel.llamabro.demo.designsystem.components.Notice
import com.suhel.llamabro.demo.designsystem.components.NumberField
import com.suhel.llamabro.demo.designsystem.components.PrimaryButton
import com.suhel.llamabro.demo.designsystem.components.RowQuestion
import com.suhel.llamabro.demo.designsystem.components.SectionLabel
import com.suhel.llamabro.demo.designsystem.components.SectionNote
import com.suhel.llamabro.demo.designsystem.components.SheetHeader
import com.suhel.llamabro.demo.designsystem.components.SwitchRow
import com.suhel.llamabro.demo.designsystem.components.TextAction
import com.suhel.llamabro.demo.designsystem.components.TextArea
import com.suhel.llamabro.demo.designsystem.components.rememberDemoSheetState
import com.suhel.llamabro.demo.designsystem.effects.Unfold
import com.suhel.llamabro.demo.designsystem.foundation.DemoShapes
import com.suhel.llamabro.demo.designsystem.foundation.DemoSpacing
import com.suhel.llamabro.demo.designsystem.foundation.DemoType
import com.suhel.llamabro.demo.designsystem.foundation.LocalDemoColors
import com.suhel.llamabro.demo.designsystem.layout.Inline
import com.suhel.llamabro.demo.designsystem.layout.Stack
import com.suhel.llamabro.demo.designsystem.patterns.chat.MarkdownBlocks
import com.suhel.llamabro.demo.designsystem.patterns.chat.MarkdownText

/*
 * The app's sheets, and there are no others (docs/design/design-system.md, rules 26 to 29): a menu, a choice, options,
 * details and reading. Each takes what it shows, not a layout, and starts with its title. The one that takes a layout
 * is a model's card, a details sheet whose facts are a whole page. Each has a body without the window, for previews and
 * tests, where a modal window can't be drawn.
 */

/** One row of a [MenuSheet]: something to do, or a switch. Every row of a menu has an icon. */
@Immutable
sealed interface MenuItem {
    val title: String
    val icon: ImageVector

    /** Does something. [danger] starts a deletion, and [question] then takes the row's place. */
    data class Action(
        override val title: String,
        override val icon: ImageVector,
        val onClick: () -> Unit,
        val subtitle: String? = null,
        val danger: Boolean = false,
        val question: RowQuestion? = null,
    ) : MenuItem

    /** Turns something on or off; the menu stays open. */
    data class Switch(
        override val title: String,
        override val icon: ImageVector,
        val checked: Boolean,
        val onChange: (Boolean) -> Unit,
        val subtitle: String? = null,
        /** The row's test tag. */
        val tag: String = "",
    ) : MenuItem
}

/**
 * A name or a note edited in its menu, in the rows' place: what it is now, its [placeholder], and Save ([canSave]). A
 * save that failed shows its [error] under the field, which keeps its text (rule 22).
 */
@Immutable
data class MenuField(
    val value: String,
    val onValue: (String) -> Unit,
    val placeholder: String,
    val save: TextAction,
    val canSave: Boolean,
    val error: MenuFieldError? = null,
)

/** What a save that failed says: [lead], in the danger ink, then [text] in the muted one ("Try again."). */
@Immutable
data class MenuFieldError(val lead: String, val text: String)

/**
 * Things to do, and switches, under their [title]. While there is a [field], it and its Save are in the rows' place.
 */
@Composable
fun MenuSheet(
    title: String,
    items: List<MenuItem>,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    field: MenuField? = null,
) {
    DemoSheet(onDismissRequest = onDismiss) { MenuBody(title, items, modifier, field) }
}

/** A [MenuSheet] without its window; [modifier] is its list's. */
@Composable
fun ColumnScope.MenuBody(
    title: String,
    items: List<MenuItem>,
    modifier: Modifier = Modifier,
    field: MenuField? = null,
) {
    SheetHeader(title)
    if (field != null) {
        TextArea(field.value, field.onValue, field.placeholder, Modifier.fillMaxWidth(), minLines = 1)
        field.error?.let { Notice(it.text, inset = false, lead = it.lead) }
        PrimaryButton(field.save.label, field.save.onClick, Modifier.fillMaxWidth(), enabled = field.canSave)
        return
    }
    GroupedList(modifier, DividerInset.Text) { for (item in items) row(item.title) { MenuRow(item) } }
}

@Composable
private fun MenuRow(item: MenuItem) {
    when (item) {
        is MenuItem.Action -> {
            AskInPlace(item.question, inset = DividerInset.Text) {
                ListRow(
                    item.title,
                    subtitle = item.subtitle,
                    leading = item.icon,
                    onClick = item.onClick,
                    titleKind = if (item.danger) ListRowTitle.Danger else ListRowTitle.Standard,
                )
            }
        }

        is MenuItem.Switch -> {
            SwitchRow(
                item.title,
                item.checked,
                item.onChange,
                Modifier.testTag(item.tag),
                subtitle = item.subtitle,
                leading = item.icon,
            )
        }
    }
}

/** What a sheet of rows is made of: lists, each with its label when it has one. */
@Immutable
interface SheetSections {
    /**
     * A list of [rows], under its [label], with a [note] under it; [tag] is its test tag. Its [key] is its own in the
     * sheet, so that a section that comes or goes before it leaves its rows as they are.
     */
    fun list(
        label: String? = null,
        inset: DividerInset = DividerInset.Edge,
        note: String? = null,
        tag: String = "",
        key: String = label ?: tag,
        rows: GroupScope.() -> Unit,
    )
}

/** What an [OptionsSheet] is made of: lists, and short choices as chips. */
@Immutable
interface OptionSections : SheetSections {
    /** One of a few short [options] under a [label]; [range] unfolds under them while it is there. */
    fun chips(
        label: String,
        options: List<String>,
        selected: Int,
        onSelect: (Int) -> Unit,
        range: NumberRange? = null,
    )
}

/** A range typed as two numbers in a [unit], and why they don't make one ([problem]); [problemTag] is its test tag. */
@Immutable
data class NumberRange(
    val from: String,
    val to: String,
    val onFrom: (String) -> Unit,
    val onTo: (String) -> Unit,
    val unit: String,
    val problem: String?,
    val problemTag: String = "",
)

/** What the sections collect: each part, in order. */
private class Parts : OptionSections {
    val sections = mutableListOf<Pair<String, @Composable () -> Unit>>()

    override fun list(
        label: String?,
        inset: DividerInset,
        note: String?,
        tag: String,
        key: String,
        rows: GroupScope.() -> Unit,
    ) {
        sections += key to {
            Stack(DemoSpacing.block) {
                if (label != null) SectionLabel(label)
                GroupedList(Modifier.testTag(tag).thenIfChoice(inset), inset, rows)
                if (note != null) SectionNote(note)
            }
        }
    }

    override fun chips(
        label: String,
        options: List<String>,
        selected: Int,
        onSelect: (Int) -> Unit,
        range: NumberRange?,
    ) {
        sections += label to {
            Stack(DemoSpacing.block) {
                SectionLabel(label)
                ChoiceChips(options, selected, onSelect)
                Unfold(range) { RangeFields(it) }
            }
        }
    }
}

/** A list of choices is one group to a screen reader. */
private fun Modifier.thenIfChoice(inset: DividerInset): Modifier =
    if (inset == DividerInset.Choice) selectableGroup() else this

/** A [NumberRange]'s two fields, with what is wrong with them under them, as under any field. */
@Composable
private fun RangeFields(range: NumberRange) {
    Stack(DemoSpacing.inline) {
        Inline(DemoSpacing.block, Modifier.fillMaxWidth()) {
            NumberField(range.from, range.onFrom, stringResource(R.string.ds_from), range.unit, Modifier.weight(1f))
            NumberField(range.to, range.onTo, stringResource(R.string.ds_to), range.unit, Modifier.weight(1f))
        }
        Unfold(range.problem) { SectionNote(it, Modifier.testTag(range.problemTag), problem = true) }
    }
}

/** The sections, a section's gap apart. */
@Composable
private fun Sections(content: Parts.() -> Unit, after: (@Composable () -> Unit)? = null) {
    val sections = Parts().apply(content).sections
    Stack(DemoSpacing.section) {
        for ((name, part) in sections) key(name) { part() }
        after?.invoke()
    }
}

/**
 * Chooses one of several in its first list, whose rows are a choice's ([DividerInset.Choice]); the sheet's caller
 * closes it on a choice. Its other lists, if any, are what else belongs to that choice (the chat's model: its values,
 * memory).
 */
@Composable
fun ChoiceSheet(title: String, onDismiss: () -> Unit, content: SheetSections.() -> Unit) {
    DemoSheet(onDismissRequest = onDismiss) { ChoiceBody(title, content) }
}

/** A [ChoiceSheet] without its window. */
@Composable
fun ColumnScope.ChoiceBody(title: String, content: SheetSections.() -> Unit) {
    SheetHeader(title)
    Sections(content)
}

/**
 * Options that apply at once, with [reset] at the end, which puts them all back. It is off and not gone while there is
 * nothing to put back ([canReset]): a link that came and went would move the sheet under the finger that changes it.
 */
@Composable
fun OptionsSheet(
    title: String,
    onDismiss: () -> Unit,
    reset: TextAction,
    canReset: Boolean,
    modifier: Modifier = Modifier,
    content: OptionSections.() -> Unit,
) {
    DemoSheet(onDismissRequest = onDismiss, modifier = modifier) { OptionsBody(title, reset, canReset, content) }
}

/** An [OptionsSheet] without its window. */
@Composable
fun ColumnScope.OptionsBody(title: String, reset: TextAction, canReset: Boolean, content: OptionSections.() -> Unit) {
    SheetHeader(title)
    Sections(content) { LinkUnder(reset, enabled = canReset) }
}

/** Facts under their [title], a label and its value on each row. */
@Composable
fun DetailsSheet(title: String, facts: List<Pair<String, String>>, onDismiss: () -> Unit, tag: String = "") {
    DemoSheet(onDismissRequest = onDismiss) { DetailsBody(title, facts, tag) }
}

/** A [DetailsSheet]'s facts without its window. */
@Composable
fun ColumnScope.DetailsBody(title: String, facts: List<Pair<String, String>>, tag: String = "") {
    SheetHeader(title)
    GroupedList(Modifier.testTag(tag)) {
        for ((label, value) in facts) row(label) { ListRow(label, trailing = value) }
    }
}

/**
 * A model's card: a details sheet that grows with its page ([facts]), its main button and links in the [foot]. No other
 * sheet takes a layout, and lint keeps this one to the card's file.
 */
@Composable
fun ModelDetailsSheet(
    onDismiss: () -> Unit,
    foot: @Composable ColumnScope.() -> Unit,
    state: DemoSheetState = rememberDemoSheetState(),
    facts: @Composable ColumnScope.() -> Unit,
) {
    DemoSheet(onDismissRequest = onDismiss, expandable = true, state = state, pinned = foot, content = facts)
}

/** A part of what a [ReadingSheet] shows. */
@Immutable
sealed interface ReadingPart {
    /** Markdown, in the ink as a document's own words, or [quiet] as what is around them. */
    data class Markdown(val blocks: MarkdownBlocks, val quiet: Boolean = false) : ReadingPart

    /** Markdown marked as the part that matters: the passage a reply read. */
    data class Passage(val blocks: MarkdownBlocks) : ReadingPart

    /** Text as it was written, line for line. */
    data class Plain(val text: String) : ReadingPart
}

/**
 * Text to read, which scrolls when long: its [title], a quiet [line] of where it is from, its [parts], and a small
 * [note] at its end. [tag] names its test tags: "[tag]_sheet", "[tag]_text" and "[tag]_note".
 */
@Composable
fun ReadingSheet(
    title: String,
    line: String?,
    parts: List<ReadingPart>,
    onCopyCode: (String) -> Unit,
    onDismiss: () -> Unit,
    tag: String,
    note: String? = null,
) {
    DemoSheet(onDismissRequest = onDismiss, expandable = true) {
        ReadingBody(title, line, parts, onCopyCode, tag, note)
    }
}

/** A [ReadingSheet] without its window. */
@Composable
fun ColumnScope.ReadingBody(
    title: String,
    line: String?,
    parts: List<ReadingPart>,
    onCopyCode: (String) -> Unit,
    tag: String,
    note: String? = null,
) {
    val colors = LocalDemoColors.current
    // the header's row is taller than its title, which is gap enough over the line under it
    Column(Modifier.testTag("${tag}_sheet")) {
        SheetHeader(title)
        line?.let { Text(it, color = colors.muted, style = DemoType.bodyMedium) }
    }
    if (parts.isNotEmpty()) {
        Column(
            Modifier.padding(top = DemoSpacing.block).testTag("${tag}_text"),
            verticalArrangement = Arrangement.spacedBy(DemoSpacing.block),
        ) { for (part in parts) ReadingText(part, onCopyCode) }
    }
    note?.let { Text(it, Modifier.testTag("${tag}_note"), color = colors.muted, style = DemoType.bodySmall) }
}

@Composable
private fun ReadingText(part: ReadingPart, onCopyCode: (String) -> Unit) {
    val colors = LocalDemoColors.current
    when (part) {
        is ReadingPart.Markdown -> {
            if (part.quiet) {
                MarkdownText(part.blocks, onCopyCode, page = true)
            } else {
                MarkdownText(part.blocks, onCopyCode, ink = colors.ink)
            }
        }

        // the box reaches into the gutter, so the words stay on the column the rest of the sheet's text is on
        is ReadingPart.Passage -> {
            MarkdownText(
                part.blocks,
                onCopyCode,
                Modifier
                    .bleed(DemoSpacing.block)
                    .background(colors.accentSoft, DemoShapes.card)
                    .padding(DemoSpacing.block),
                page = true,
                ink = colors.ink,
            )
        }

        is ReadingPart.Plain -> {
            Text(part.text, color = colors.ink, style = DemoType.bodyMedium)
        }
    }
}

/** Makes the content [by] wider on each side, drawn past its column and centred on it. */
private fun Modifier.bleed(by: Dp): Modifier =
    layout { measurable, constraints ->
        val extra = by.roundToPx()
        val placeable = measurable.measure(constraints.copy(maxWidth = constraints.maxWidth + 2 * extra, minWidth = 0))
        layout(constraints.maxWidth, placeable.height) { placeable.place(-extra, 0) }
    }
