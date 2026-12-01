package com.suhel.llamabro.demo.designsystem.samples

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.suhel.llamabro.demo.designsystem.components.DemoIcons
import com.suhel.llamabro.demo.designsystem.components.DividerInset
import com.suhel.llamabro.demo.designsystem.components.GroupedList
import com.suhel.llamabro.demo.designsystem.components.ListRow
import com.suhel.llamabro.demo.designsystem.components.QuietButtonStyle
import com.suhel.llamabro.demo.designsystem.components.RowAction
import com.suhel.llamabro.demo.designsystem.components.SectionLabel
import com.suhel.llamabro.demo.designsystem.components.TextAction
import com.suhel.llamabro.demo.designsystem.components.TopBar
import com.suhel.llamabro.demo.designsystem.foundation.DemoTheme
import com.suhel.llamabro.demo.designsystem.foundation.LocalDemoColors
import com.suhel.llamabro.demo.designsystem.layout.PageActionBar
import com.suhel.llamabro.demo.designsystem.layout.Screen
import com.suhel.llamabro.demo.designsystem.patterns.library.DocumentRemoval
import com.suhel.llamabro.demo.designsystem.patterns.library.DocumentRow
import com.suhel.llamabro.demo.designsystem.patterns.library.DocumentState

private val Removal =
    DocumentRemoval(
        ask = {},
        question = "Remove Lease agreement?",
        detail = "Its passages leave the library. Your file stays where it is.",
        confirm = TextAction("Remove") {},
        cancel = {},
    )

/**
 * The Library's rows in one card whose dividers start on the text: a document in the library (normal, then one with a
 * long name that wraps to three lines), one being added with its ring, one waiting, one that failed; the single
 * embedder model with its text action under them, whose "Remove" ends where the icon buttons' drawings end; and a
 * document asking in place before it is removed.
 */
@Composable
internal fun LibrarySamples() {
    SampleFrame {
        SectionLabel("Documents", note = "54 passages")
        GroupedList(dividerInset = DividerInset.Text) {
            row { DocumentRow("Fern care guide", DocumentState.Ready("Markdown · 6 passages", Removal)) }
            row {
                DocumentRow(
                    "Quarterly review of the northern region's supply chain, with the appendix on freight costs",
                    DocumentState.Ready("PDF · 12 pages · 48 passages", Removal),
                )
            }
            row {
                DocumentRow(
                    "Meeting notes.md",
                    DocumentState.Adding("Indexing · 16 of 40 passages", 0.4f, onCancel = {}),
                )
            }
            row { DocumentRow("Travel plans.txt", DocumentState.Waiting("Waiting", onCancel = {})) }
            row {
                DocumentRow(
                    "Scan 0412.pdf",
                    DocumentState.Failed("Couldn't add.", "It has no text. It may be a scan.", onDismiss = {}),
                )
            }
        }
        SectionLabel("Search index")
        GroupedList(dividerInset = DividerInset.Text) {
            row {
                ListRow(
                    "BGE Small",
                    subtitle = "On this phone · 36 MB",
                    leading = DemoIcons.Embeddings,
                    end = { RowAction(TextAction("Remove") {}, style = QuietButtonStyle.Danger) },
                )
            }
        }
        SectionLabel("Removing")
        GroupedList(dividerInset = DividerInset.Text) {
            row {
                DocumentRow(
                    "Lease agreement",
                    DocumentState.Ready("PDF · 3 pages · 9 passages", Removal, asking = true),
                )
            }
        }
    }
}

/**
 * The page's bar in a short screen with the bar floating over its foot, as on a phone: the primary with nothing in its
 * way, then blocked, off with the reason above it.
 */
@Composable
internal fun LibraryBarSamples() {
    Column {
        for (reason in listOf(null, "You can add documents once BGE Small is here.")) {
            Screen(
                topBar = { TopBar("Library", onBack = {}) },
                modifier = Modifier.height(240.dp).background(LocalDemoColors.current.canvas),
                scrolls = false,
                bottomBar = { PageActionBar("Add a document", onClick = {}, blockedBy = reason) },
            ) {
                GroupedList(dividerInset = DividerInset.Text) {
                    row { DocumentRow("Fern care guide", DocumentState.Ready("Markdown · 6 passages", Removal)) }
                }
            }
            Spacer(Modifier.height(8.dp))
        }
    }
}

@LightDarkPreviews
@Composable
private fun LibrarySamplesPreview() = DemoTheme { LibrarySamples() }

@LightDarkPreviews
@Composable
private fun LibraryBarSamplesPreview() = DemoTheme { LibraryBarSamples() }
