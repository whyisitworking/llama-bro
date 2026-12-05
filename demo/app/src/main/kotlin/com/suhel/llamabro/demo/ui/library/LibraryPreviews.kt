package com.suhel.llamabro.demo.ui.library

import androidx.compose.runtime.Composable
import androidx.compose.ui.tooling.preview.PreviewParameter
import androidx.compose.ui.tooling.preview.PreviewParameterProvider
import com.suhel.llamabro.demo.R
import com.suhel.llamabro.demo.data.Source
import com.suhel.llamabro.demo.designsystem.patterns.models.DownloadStage
import com.suhel.llamabro.demo.models.Format
import com.suhel.llamabro.demo.text.UiText
import com.suhel.llamabro.demo.text.uiText
import com.suhel.llamabro.demo.ui.models.DownloadLine
import com.suhel.llamabro.demo.ui.preview.DemoScreenPreviews
import com.suhel.llamabro.demo.ui.preview.PreviewFrame

// The Library page in each state a person can find it in (docs/design/demo-app.md §4), as the view model words them.
// The screenshot tests draw the same list, so every state has a golden.

private const val EMBEDDER = "BGE Small"
private val ON_PHONE = Format.dotted("On this phone", "36\u00A0MB")
private val ARRIVED = Format.arrivedText(12_000_000, 36_000_000)
private val A_MINUTE_LEFT = Format.timeLeftLine(60)

private val ready = EmbedderCard.Ready(EMBEDDER, ON_PHONE, removable = true)

private val ready3 =
    listOf(
        LibraryItem.Document("a", "Fern care guide", Format.dotted("Markdown", "6\u00A0passages"), removable = true),
        LibraryItem.Document("b", "Lease agreement", Format.dotted("Text", "48\u00A0passages"), removable = true),
        LibraryItem.Document("c", "Tax notes 2026", Format.dotted("Text", "88\u00A0passages"), removable = true),
    )

private val sampleSource = Source(1, "a", "Fern care guide", 0, 10, emptyList(), "")

private val hits =
    listOf(
        SearchHit(
            "a:1",
            Format.dotted("Fern care guide", "Watering"),
            "Water the fern when the top inch of soil is dry, about once a week.",
            sampleSource,
        ),
        SearchHit(
            "a:2",
            Format.dotted("Fern care guide", "Light"),
            "Bright, indirect light. Keep it out of the afternoon sun.",
            sampleSource,
        ),
        SearchHit(
            "b:1",
            Format.dotted("Lease agreement", "Garden"),
            "The tenant waters the garden beds weekly from May to September.",
            sampleSource,
        ),
    )

private fun add(label: String, blockedBy: String? = null) = LibraryBar(LibraryBar.Kind.Add, label, blockedBy)

private val addBar = add("Add a document")

private fun page(
    embedder: EmbedderCard = ready,
    items: List<LibraryItem> = ready3,
    bar: LibraryBar = addBar,
    notice: PageNotice? = null,
    // the field is drawn once there is something to search and the embedder is ready
    search: SearchOutcome? = SearchOutcome.Idle.takeIf { embedder is EmbedderCard.Ready && items.isNotEmpty() },
) = LibraryPage(embedder, items, "142\u00A0passages", bar, notice, search)

private fun waitingForEmbedder(embedder: EmbedderCard) =
    page(embedder, emptyList(), add("Add a document", "You can add documents once $EMBEDDER is here."))

private val withoutDelete = ready3.map { it.copy(removable = false) }

internal data class LibraryPreview(
    val name: String,
    val page: LibraryPage,
    val asking: Asking = Asking(),
    val query: String = "",
) {
    override fun toString() = name
}

internal val libraryStates =
    listOf(
        LibraryPreview(
            "NoEmbedder",
            page(
                EmbedderCard.Missing(EMBEDDER, Format.dotted("Needed to index and search", "36\u00A0MB")),
                emptyList(),
                LibraryBar(LibraryBar.Kind.Get, "Download ${Format.dotted(EMBEDDER, "36\u00A0MB")}"),
            ),
        ),
        LibraryPreview(
            "GettingEmbedder",
            waitingForEmbedder(
                arriving(DownloadStage.Downloading, Format.dottedText(ARRIVED, A_MINUTE_LEFT)),
            ),
        ),
        LibraryPreview(
            "EmbedderPaused",
            waitingForEmbedder(
                arriving(DownloadStage.Paused, ARRIVED),
            ),
        ),
        LibraryPreview(
            "EmbedderStopped",
            waitingForEmbedder(
                arriving(
                    DownloadStage.Stopped,
                    uiText(R.string.limit_connection_dropped),
                    uiText(R.string.models_download_kept, ARRIVED),
                ),
            ),
        ),
        LibraryPreview("ReadyEmpty", page(items = emptyList())),
        LibraryPreview("Documents", page()),
        LibraryPreview(
            "Importing",
            page(
                items =
                    ready3 +
                        listOf(
                            LibraryItem.Adding(
                                "content://files/inventory",
                                "Flat inventory",
                                Format.dotted("Indexing", "16 of 40\u00A0passages"),
                                0.4f,
                            ),
                            LibraryItem.Adding(
                                "content://files/boiler",
                                "Boiler manual",
                                "Waiting",
                                0f,
                                waiting = true,
                            ),
                        ),
                embedder = ready.copy(removable = false),
            ),
        ),
        LibraryPreview(
            "FailedImport",
            page(
                items =
                    ready3 +
                        listOf(
                            LibraryItem.Failed(
                                "x",
                                "Scan 0412.pdf",
                                "Couldn't add.",
                                "It has no text. It may be a scan.",
                            ),
                            LibraryItem.Failed("y", "Dump.txt", "Couldn't add.", "It's larger than 8\u00A0MB."),
                        ),
            ),
        ),
        LibraryPreview(
            "AnotherEmbedderBuiltIt",
            page(
                EmbedderCard.Mismatch(
                    EMBEDDER,
                    "Built by another embedder. Rebuild to search.",
                    "Rebuilding indexes your 3\u00A0documents again with $EMBEDDER. Nothing is deleted.",
                ),
                withoutDelete,
                LibraryBar(LibraryBar.Kind.Rebuild, "Rebuild the index"),
            ),
        ),
        LibraryPreview(
            "Rebuilding",
            page(
                EmbedderCard.Rebuilding(EMBEDDER, Format.dotted("Rebuilding", "48 of 142\u00A0passages"), 0.34f),
                withoutDelete,
                add("Add a document", "You can add documents once the rebuild is done."),
            ),
        ),
        LibraryPreview("RemovingADocument", page(), Asking(document = "b")),
        LibraryPreview("RemovingTheEmbedder", page(items = emptyList()), Asking(embedder = true)),
        LibraryPreview("Searching", page(search = SearchOutcome.Searching), query = "how often to water"),
        LibraryPreview(
            "SearchResults",
            page(search = SearchOutcome.Found("3\u00A0passages", hits)),
            query = "how often to water",
        ),
        LibraryPreview(
            "SearchNothingFound",
            page(search = SearchOutcome.NothingFound("Nothing in your documents matches that.")),
            query = "zebra",
        ),
        LibraryPreview(
            "SearchFailed",
            page(
                search =
                    SearchOutcome.Failed(
                        PageNotice("Couldn't search your documents.", "Your documents are unchanged."),
                        retryable = true,
                    ),
            ),
            query = "water",
        ),
        LibraryPreview(
            "Notice",
            page(notice = PageNotice("Couldn't remove Lease agreement.", "It is still in the library.")),
        ),
        LibraryPreview("NoFilePicker", page(notice = PageNotice(null, "This phone has no file picker."))),
    )

internal class LibraryStates : PreviewParameterProvider<LibraryPreview> {
    override val values = libraryStates.asSequence()
}

@DemoScreenPreviews
@Composable
internal fun LibraryContentPreview(
    @PreviewParameter(LibraryStates::class) p: LibraryPreview,
) {
    PreviewFrame { LibraryContent(p.page, LibraryActions(onBack = {}), asking = p.asking, query = p.query) }
}

/** The embedder a third of the way, at [stage]. */
private fun arriving(stage: DownloadStage, detail: UiText, kept: UiText? = null) =
    EmbedderCard.Arriving(EMBEDDER, DownloadLine(stage, "Q8_0", 0.33f, detail, kept))
