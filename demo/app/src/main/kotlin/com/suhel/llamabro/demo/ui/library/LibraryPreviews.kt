package com.suhel.llamabro.demo.ui.library

import androidx.annotation.StringRes
import androidx.compose.runtime.Composable
import androidx.compose.ui.tooling.preview.PreviewParameter
import androidx.compose.ui.tooling.preview.PreviewParameterProvider
import com.suhel.llamabro.demo.R
import com.suhel.llamabro.demo.data.Source
import com.suhel.llamabro.demo.designsystem.patterns.models.DownloadStage
import com.suhel.llamabro.demo.library.ImportRefused
import com.suhel.llamabro.demo.models.Format
import com.suhel.llamabro.demo.text.DOT
import com.suhel.llamabro.demo.text.UiText
import com.suhel.llamabro.demo.text.asUiText
import com.suhel.llamabro.demo.text.uiPlural
import com.suhel.llamabro.demo.text.uiText
import com.suhel.llamabro.demo.ui.models.DownloadLine
import com.suhel.llamabro.demo.ui.preview.DemoScreenPreviews
import com.suhel.llamabro.demo.ui.preview.PreviewFrame
import com.suhel.llamabro.rag.IngestProgress

// The Library page in each state a person can find it in (docs/design/demo-app.md §4), as the view model words them.
// The screenshot tests draw the same list, so every state has a golden.

private const val EMBEDDER = "BGE Small"
private const val EMBEDDER_BYTES = 36_000_000L
private val ON_PHONE = Format.dottedText(uiText(R.string.common_on_this_phone), Format.sizeText(EMBEDDER_BYTES))
private val ARRIVED = Format.arrivedText(12_000_000, 36_000_000)
private val A_MINUTE_LEFT = Format.timeLeftLine(60)

private val ready = EmbedderCard.Ready(EMBEDDER, ON_PHONE, removable = true)

private val ready3 =
    listOf(
        LibraryItem.Document("a", "Fern care guide", detail(R.string.library_kind_markdown, 6), removable = true),
        LibraryItem.Document("b", "Lease agreement", detail(R.string.library_kind_text, 48), removable = true),
        LibraryItem.Document("c", "Tax notes 2026", detail(R.string.library_kind_text, 88), removable = true),
    )

private val sampleSource = Source(1, "a", "Fern care guide", 0, 10, emptyList(), "")

private val hits =
    listOf(
        SearchHit(
            "a:1",
            listOf("Fern care guide", "Watering").joinToString(DOT),
            "Water the fern when the top inch of soil is dry, about once a week.",
            sampleSource,
        ),
        SearchHit(
            "a:2",
            listOf("Fern care guide", "Light").joinToString(DOT),
            "Bright, indirect light. Keep it out of the afternoon sun.",
            sampleSource,
        ),
        SearchHit(
            "b:1",
            listOf("Lease agreement", "Garden").joinToString(DOT),
            "The tenant waters the garden beds weekly from May to September.",
            sampleSource,
        ),
    )

private fun add(blockedBy: UiText? = null) =
    LibraryBar(LibraryBar.Kind.Add, uiText(R.string.library_add_a_document), blockedBy)

private val addBar = add()

private fun page(
    embedder: EmbedderCard = ready,
    items: List<LibraryItem> = ready3,
    bar: LibraryBar = addBar,
    notice: PageNotice? = null,
    // the field is drawn once there is something to search and the embedder is ready
    search: SearchOutcome? = SearchOutcome.Idle.takeIf { embedder is EmbedderCard.Ready && items.isNotEmpty() },
) = LibraryPage(embedder, items, passageCount(142), bar, notice, search)

private fun waitingForEmbedder(embedder: EmbedderCard) =
    page(embedder, emptyList(), add(uiText(R.string.library_add_once_embedder_here, EMBEDDER)))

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
                EmbedderCard.Missing(
                    EMBEDDER,
                    Format.dottedText(uiText(R.string.library_needed_to_index), Format.sizeText(EMBEDDER_BYTES)),
                ),
                emptyList(),
                LibraryBar(
                    LibraryBar.Kind.Get,
                    uiText(
                        R.string.common_download_named,
                        Format.dottedText(EMBEDDER.asUiText(), Format.sizeText(EMBEDDER_BYTES)),
                    ),
                ),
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
                                passages(uiText(R.string.library_indexing), IngestProgress.Embedded(16, 40)).first,
                                0.4f,
                            ),
                            LibraryItem.Adding(
                                "content://files/boiler",
                                "Boiler manual",
                                uiText(R.string.library_waiting),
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
                                uiText(R.string.library_not_added),
                                refusal(ImportRefused.Reason.PdfNoText),
                            ),
                            LibraryItem.Failed(
                                "y",
                                "Dump.txt",
                                uiText(R.string.library_not_added),
                                refusal(ImportRefused.Reason.TooLarge),
                            ),
                        ),
            ),
        ),
        LibraryPreview(
            "AnotherEmbedderBuiltIt",
            page(
                EmbedderCard.Mismatch(
                    EMBEDDER,
                    uiText(R.string.library_built_by_another),
                    uiPlural(R.plurals.library_rebuild_note, 3, 3, EMBEDDER),
                ),
                withoutDelete,
                LibraryBar(LibraryBar.Kind.Rebuild, uiText(R.string.library_rebuild_the_index)),
            ),
        ),
        LibraryPreview(
            "Rebuilding",
            page(
                EmbedderCard.Rebuilding(
                    EMBEDDER,
                    passages(uiText(R.string.library_rebuilding), IngestProgress.Embedded(48, 142)).first,
                    0.34f,
                ),
                withoutDelete,
                add(uiText(R.string.library_add_once_rebuilt)),
            ),
        ),
        LibraryPreview("RemovingADocument", page(), Asking(document = "b")),
        LibraryPreview("RemovingTheEmbedder", page(items = emptyList()), Asking(embedder = true)),
        LibraryPreview("Searching", page(search = SearchOutcome.Searching), query = "how often to water"),
        LibraryPreview(
            "SearchResults",
            page(search = SearchOutcome.Found(passageCount(3), hits)),
            query = "how often to water",
        ),
        LibraryPreview(
            "SearchNothingFound",
            page(search = SearchOutcome.NothingFound(uiText(R.string.library_nothing_found))),
            query = "zebra",
        ),
        LibraryPreview(
            "SearchFailed",
            page(
                search =
                    SearchOutcome.Failed(
                        PageNotice(
                            uiText(R.string.library_search_failed),
                            uiText(R.string.library_documents_unchanged),
                        ),
                        retryable = true,
                    ),
            ),
            query = "water",
        ),
        LibraryPreview(
            "Notice",
            page(
                notice =
                    PageNotice(
                        uiText(R.string.library_remove_failed, "Lease agreement"),
                        uiText(R.string.library_still_in_library),
                    ),
            ),
        ),
        LibraryPreview("NoFilePicker", page(notice = PageNotice(null, uiText(R.string.common_no_file_picker)))),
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

/** A document's line: its [kind] and its [passages]. */
private fun detail(
    @StringRes kind: Int,
    passages: Int,
) = Format.dottedText(uiText(kind), passageCount(passages))

/** The embedder a third of the way, at [stage]. */
private fun arriving(stage: DownloadStage, detail: UiText, kept: UiText? = null) =
    EmbedderCard.Arriving(EMBEDDER, DownloadLine(stage, "Q8_0", 0.33f, detail, kept))
