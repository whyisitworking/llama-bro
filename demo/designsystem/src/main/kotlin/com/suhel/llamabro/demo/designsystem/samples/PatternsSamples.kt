package com.suhel.llamabro.demo.designsystem.samples

import androidx.compose.foundation.layout.Row
import androidx.compose.runtime.Composable
import com.suhel.llamabro.demo.designsystem.components.AskInPlace
import com.suhel.llamabro.demo.designsystem.components.Choice
import com.suhel.llamabro.demo.designsystem.components.ChoiceRow
import com.suhel.llamabro.demo.designsystem.components.CloseAction
import com.suhel.llamabro.demo.designsystem.components.DemoIcons
import com.suhel.llamabro.demo.designsystem.components.DividerInset
import com.suhel.llamabro.demo.designsystem.components.GroupedList
import com.suhel.llamabro.demo.designsystem.components.LinkUnder
import com.suhel.llamabro.demo.designsystem.components.ListRow
import com.suhel.llamabro.demo.designsystem.components.ListRowTitle
import com.suhel.llamabro.demo.designsystem.components.Notice
import com.suhel.llamabro.demo.designsystem.components.PageIntro
import com.suhel.llamabro.demo.designsystem.components.RowAction
import com.suhel.llamabro.demo.designsystem.components.RowCopyAction
import com.suhel.llamabro.demo.designsystem.components.RowDeleteAction
import com.suhel.llamabro.demo.designsystem.components.RowFoldMark
import com.suhel.llamabro.demo.designsystem.components.RowQuestion
import com.suhel.llamabro.demo.designsystem.components.RowValue
import com.suhel.llamabro.demo.designsystem.components.SectionNote
import com.suhel.llamabro.demo.designsystem.components.SheetFrame
import com.suhel.llamabro.demo.designsystem.components.SwitchRow
import com.suhel.llamabro.demo.designsystem.components.TextAction
import com.suhel.llamabro.demo.designsystem.components.choices
import com.suhel.llamabro.demo.designsystem.foundation.DemoTheme
import com.suhel.llamabro.demo.designsystem.layout.Section
import com.suhel.llamabro.demo.designsystem.patterns.chat.ChatDownloadStrip
import com.suhel.llamabro.demo.designsystem.patterns.chat.DocumentChip
import com.suhel.llamabro.demo.designsystem.patterns.chat.DocumentLabel
import com.suhel.llamabro.demo.designsystem.patterns.chat.LimitLine
import com.suhel.llamabro.demo.designsystem.patterns.chat.MarkdownBlock
import com.suhel.llamabro.demo.designsystem.patterns.chat.MarkdownBlocks
import com.suhel.llamabro.demo.designsystem.patterns.chat.MarkdownSpan
import com.suhel.llamabro.demo.designsystem.patterns.chat.ReplyAction
import com.suhel.llamabro.demo.designsystem.patterns.chat.ReplyActions
import com.suhel.llamabro.demo.designsystem.patterns.chat.Thumbnail
import com.suhel.llamabro.demo.designsystem.patterns.models.DownloadStage
import com.suhel.llamabro.demo.designsystem.patterns.models.DownloadView
import com.suhel.llamabro.demo.designsystem.patterns.models.DownloadsCard
import com.suhel.llamabro.demo.designsystem.patterns.sheets.ChoiceBody
import com.suhel.llamabro.demo.designsystem.patterns.sheets.DetailsBody
import com.suhel.llamabro.demo.designsystem.patterns.sheets.MenuBody
import com.suhel.llamabro.demo.designsystem.patterns.sheets.MenuField
import com.suhel.llamabro.demo.designsystem.patterns.sheets.MenuFieldError
import com.suhel.llamabro.demo.designsystem.patterns.sheets.MenuItem
import com.suhel.llamabro.demo.designsystem.patterns.sheets.NumberRange
import com.suhel.llamabro.demo.designsystem.patterns.sheets.OptionsBody
import com.suhel.llamabro.demo.designsystem.patterns.sheets.ReadingBody
import com.suhel.llamabro.demo.designsystem.patterns.sheets.ReadingPart

/** Every kind of row (rule 7), in the lists they are in, and a question in a row's place (rule 18). */
@Composable
internal fun RowKindSamples() {
    SampleFrame {
        GroupedList {
            row { ListRow("Opens a page", subtitle = "What it's set to now", chevron = true, onClick = {}) }
            row { ListRow("Does something", onClick = {}) }
            row { SwitchRow("Turns on or off", checked = true, onCheckedChange = {}, subtitle = "What it changes") }
            row { ListRow("Shows a value", trailing = "16.5 tok/s") }
            row { ListRow("A value over an action", end = { RowValue("200") }) }
            row { ListRow("Copies a value", control = { RowCopyAction("Copy", {}) }) }
            row { ListRow("Opens in place", control = { RowFoldMark(open = false) }, onClick = {}) }
            row { ListRow("Has another action", end = { RowAction(TextAction("Unload") {}) }) }
        }
        GroupedList(dividerInset = DividerInset.Text) {
            row {
                ListRow(
                    "Can be removed",
                    subtitle = "Its bin asks first",
                    leading = DemoIcons.Document,
                    control = { RowDeleteAction("Remove", {}) },
                )
            }
            row { AskInPlace(question, inset = DividerInset.Text) {} }
            row {
                ListRow(
                    "Delete",
                    leading = DemoIcons.Delete,
                    titleKind = ListRowTitle.Danger,
                    onClick = {},
                )
            }
        }
        GroupedList(dividerInset = DividerInset.Choice) {
            row { ChoiceRow("The chosen one", selected = true, onClick = {}, subtitle = "What it means") }
            row { ChoiceRow("Can't be chosen", selected = false, onClick = {}, subtitle = "Why", enabled = false) }
        }
        AskInPlace(question.copy(title = "Make a new key?", confirm = TextAction("New key") {}, danger = false)) {}
    }
}

private val question =
    RowQuestion(
        "Remove Lease agreement?",
        TextAction("Remove") {},
        onCancel = {},
        detail = "Its passages leave the library. Your file stays where it is.",
    )

/** A page's words, and what it says when something is empty, failed or can't be done (rules 20 to 25). */
@Composable
internal fun MessageSamples() {
    SampleFrame {
        PageIntro("What the page is for.", detail = "How it works, in a line or two.")
        LinkUnder(TextAction("Get a token on Hugging Face") {}, inset = false)
        Notice("Try again.", lead = "Couldn't cancel Gemma 3 4B.", onClose = {})
        Notice("You're offline, so Hugging Face can't be searched.", action = TextAction("Try again") {})
        Section("An empty section") {
            Notice("No chat models on this phone yet.", action = TextAction("Get a model") {})
        }
        SectionNote("Type a number from 0 to 2.", problem = true)
        LinkUnder(TextAction("Reset to defaults") {})
        LimitLine("This phone has no photo picker.", null, onDismiss = {})
        LimitLine("The reply stopped.", TextAction("Try again") {})
        Row { CloseAction({}) }
    }
}

/** The parts of a chat that are on their own: its attachments, a reply's actions, and the downloads' two strips. */
@Composable
internal fun ChatPartSamples() {
    SampleFrame {
        DocumentChip(DocumentLabel("Lease agreement.pdf", "12 pages"), onRemove = {})
        DocumentChip(DocumentLabel("Lease agreement.pdf", "12 pages"))
        Thumbnail(rememberSamplePhoto(), "Photo", "Remove the photo", onRemove = {})
        ReplyActions(easeIn = false) {
            ReplyAction(DemoIcons.Copy, "Copy", {})
            ReplyAction(DemoIcons.Share, "Share", {})
            ReplyAction(DemoIcons.Regenerate, "Regenerate", {})
        }
        ChatDownloadStrip(0.41f, "Downloading · 41%", "Downloading · 41%", onClick = {})
        DownloadsCard(
            listOf(
                "Llama 3.2 3B" to DownloadView(DownloadStage.Stopped, "Q4_K_M", 0.5f, "The connection dropped"),
                "Gemma 3 4B" to DownloadView(DownloadStage.Downloading, "Q4_K_M", 0.4f, "1.0 of 2.5 GB · 6 min left"),
            ),
            more = "and 2 more",
            onOpen = {},
        )
    }
}

/** The menu, choice and options sheets (rules 26 to 28), each without its window. */
@Composable
internal fun SheetKindSamples() {
    SampleFrame {
        SheetFrame { MenuBody("Menu", menu) }
        SheetFrame {
            val field = MenuField("Portfolio bio", {}, "Chat name", TextAction("Save") {}, canSave = true)
            MenuBody("Menu with its field", emptyList(), field = field)
        }
        SheetFrame {
            val failed = MenuFieldError("Couldn't send the report.", "Try again.")
            val field = MenuField("", {}, "What's wrong?", TextAction("Send report") {}, canSave = true, error = failed)
            MenuBody("Menu with its field, failed", emptyList(), field = field)
        }
        SheetFrame {
            ChoiceBody("Choice") {
                list(inset = DividerInset.Choice) {
                    choices(
                        listOf(
                            Choice(0, "Off", "Answers straight away"),
                            Choice(1, "Balanced", "Thinks it through"),
                        ),
                        selected = 1,
                        onSelect = {},
                    )
                }
            }
        }
        SheetFrame {
            OptionsBody("Options", reset = TextAction("Reset to defaults") {}, canReset = true) {
                chips(
                    "Size",
                    listOf("Fits this phone", "Any size", "Custom"),
                    selected = 2,
                    onSelect = {},
                    range = NumberRange("8", "4", {}, {}, "B", "From is more than To. Still 1B to 4B."),
                )
                list(note = "A note under its list.") {
                    row { SwitchRow("Sees images", checked = true, onCheckedChange = {}) }
                }
            }
        }
    }
}

private val menu =
    listOf(
        MenuItem.Action("Photo", DemoIcons.Image, {}),
        MenuItem.Action("Document", DemoIcons.Document, {}, subtitle = "PDF, text or Markdown"),
        MenuItem.Switch("Use my library", DemoIcons.Library, checked = true, onChange = {}),
        MenuItem.Action("Delete", DemoIcons.Delete, {}, danger = true),
    )

/** The details and reading sheets (rule 29), each without its window. */
@Composable
internal fun ReadingSheetSamples() {
    SampleFrame {
        SheetFrame { DetailsBody("Details", listOf("Model" to "Qwen3.5 4B", "Speed" to "16.5 tok/s")) }
        SheetFrame {
            ReadingBody(
                "Reading",
                "Care guide › Watering",
                listOf(
                    ReadingPart.Markdown(words("What is around the passage, quiet."), quiet = true),
                    ReadingPart.Passage(words("The passage that a reply read.")),
                    ReadingPart.Markdown(words("A document's own words.")),
                    ReadingPart.Plain("A licence, as it was written."),
                ),
                onCopyCode = {},
                tag = "sample",
                note = "Only the start is shown.",
            )
        }
    }
}

private fun words(text: String) = MarkdownBlocks(listOf(MarkdownBlock.Paragraph(listOf(MarkdownSpan(text)))))

@LightDarkPreviews
@Composable
private fun RowKindPreview() = DemoTheme { RowKindSamples() }

@LightDarkPreviews
@Composable
private fun MessagePreview() = DemoTheme { MessageSamples() }

@LightDarkPreviews
@Composable
private fun ChatPartPreview() = DemoTheme { ChatPartSamples() }

@LightDarkPreviews
@Composable
private fun SheetKindPreview() = DemoTheme { SheetKindSamples() }

@LightDarkPreviews
@Composable
private fun ReadingSheetPreview() = DemoTheme { ReadingSheetSamples() }
