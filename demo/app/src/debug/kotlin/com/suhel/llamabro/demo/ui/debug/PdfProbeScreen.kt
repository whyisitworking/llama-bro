package com.suhel.llamabro.demo.ui.debug

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.style.TextOverflow
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.suhel.llamabro.demo.designsystem.components.DemoIcons
import com.suhel.llamabro.demo.designsystem.components.EdgeChip
import com.suhel.llamabro.demo.designsystem.components.GroupedList
import com.suhel.llamabro.demo.designsystem.components.IconAction
import com.suhel.llamabro.demo.designsystem.components.ListRow
import com.suhel.llamabro.demo.designsystem.components.Notice
import com.suhel.llamabro.demo.designsystem.components.PrimaryButton
import com.suhel.llamabro.demo.designsystem.components.ThinBar
import com.suhel.llamabro.demo.designsystem.components.TopBar
import com.suhel.llamabro.demo.designsystem.foundation.DemoSpacing
import com.suhel.llamabro.demo.designsystem.foundation.DemoType
import com.suhel.llamabro.demo.designsystem.foundation.LocalDemoColors
import com.suhel.llamabro.demo.designsystem.layout.BottomBar
import com.suhel.llamabro.demo.designsystem.layout.Screen
import com.suhel.llamabro.demo.designsystem.layout.Section
import java.util.Locale

/** The debug PDF screen with its view model: the system's picker for PDFs, and the files it hands back. */
@Composable
fun PdfProbeScreen(viewModel: PdfProbeViewModel, onClose: () -> Unit) {
    val rows by viewModel.rows.collectAsStateWithLifecycle()
    val picks by viewModel.picks.collectAsStateWithLifecycle()
    val pickStart by viewModel.pickStart.collectAsStateWithLifecycle()
    val picker =
        rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
            if (uris.isNotEmpty()) viewModel.probe(uris)
        }
    PdfProbeContent(
        viewModel.device,
        rows,
        busy = picks > 0,
        pickStart = pickStart,
        onChoose = { picker.launch(arrayOf(PDF_MIME_TYPE)) },
        onClose = onClose,
    )
}

/**
 * The screen, stateless: the phone and the reader it will use, one line per picked file, and Choose PDFs at the foot.
 * While [busy] the button says how far this pick's reading is ([pickStart] is where its rows begin) and waits; it
 * stays off on a phone with no reader.
 */
@Composable
fun PdfProbeContent(
    device: PdfProbeDevice,
    rows: List<PdfProbeRow>,
    busy: Boolean,
    pickStart: Int,
    onChoose: () -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Screen(
        topBar = {
            TopBar("PDF text probe", onBack = null, end = { IconAction(DemoIcons.Close, "Close", onClose) })
        },
        modifier = modifier.testTag("pdf_probe"),
        bottomBar = {
            BottomBar {
                PrimaryButton(
                    if (busy) readingLabel(rows.drop(pickStart)) else "Choose PDFs",
                    onChoose,
                    Modifier.fillMaxWidth().testTag("pdf_probe_choose"),
                    enabled = !busy && device.unsupportedReason == null,
                )
            }
        },
    ) {
        Section("Phone") {
            device.unsupportedReason?.let { Notice(it, failure = true) }
            GroupedList {
                row { ListRow("Android", trailing = "${device.release} · API ${device.sdkInt}") }
                row { ListRow("Android S extension", trailing = device.sExtension?.toString() ?: "None") }
                row { ListRow("Reader", trailing = device.reader) }
            }
        }
        Section("Files") {
            if (rows.isEmpty()) {
                Notice("No files yet. Choose PDFs to read their text.")
            } else {
                GroupedList(Modifier.testTag("pdf_probe_files")) {
                    for (row in rows) row { FileRow(row) }
                }
            }
        }
    }
}

/** "Reading 2 of 5…": the file being read among the [rows] of one pick; just "Reading…" before any is listed. */
internal fun readingLabel(rows: List<PdfProbeRow>): String {
    val unfinished = rows.count { it !is PdfProbeRow.Finished }
    return if (unfinished == 0) "Reading…" else "Reading ${rows.size - unfinished + 1} of ${rows.size}…"
}

@Composable
private fun FileRow(row: PdfProbeRow) {
    Column {
        when (row) {
            is PdfProbeRow.Queued -> {
                RowHeader(row.file.name, "Waiting")
            }

            is PdfProbeRow.Running -> {
                RowHeader(row.file.name, row.progress.line())
                // from Opening on, so the bar's place is taken before the first page and the rows below hold still
                ThinBar(
                    row.progress?.let { it.pagesDone.toFloat() / it.pages.coerceAtLeast(1) } ?: 0f,
                    Modifier.padding(horizontal = DemoSpacing.item).padding(bottom = DemoSpacing.block),
                )
            }

            is PdfProbeRow.Finished -> {
                FinishedRow(row.record)
            }
        }
    }
}

/**
 * A file row's name over its subtitle, with the same inset above and below on every row. [ListRow] is not used: it
 * centres its text in a 72 dp minimum, which sits a row with a short subtitle lower than one without, and the detail
 * lines below a row would then start at different gaps from its subtitle.
 */
@Composable
private fun RowHeader(title: String, subtitle: String) {
    val colors = LocalDemoColors.current
    Column(
        Modifier.fillMaxWidth().padding(horizontal = DemoSpacing.item).padding(vertical = DemoSpacing.block),
        verticalArrangement = Arrangement.spacedBy(DemoSpacing.inline),
    ) {
        Text(
            title,
            color = colors.ink,
            style = DemoType.title,
            maxLines = TITLE_LINES,
            overflow = TextOverflow.Ellipsis,
        )
        Text(
            subtitle,
            color = colors.muted,
            style = DemoType.bodyMedium,
            maxLines = SUBTITLE_LINES,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun FinishedRow(record: PdfProbeRecord) {
    val colors = LocalDemoColors.current
    val edge = Modifier.padding(horizontal = DemoSpacing.item).padding(bottom = DemoSpacing.block)
    RowHeader(record.name, if (record.error != null) record.sizeLine() else record.summaryLine())
    if (record.error != null) {
        Text(
            buildAnnotatedString {
                append(record.error)
                // the first word in the danger ink and the rest muted, as a failure Notice says it
                val firstWord = record.error.indexOf(' ').takeIf { it > 0 } ?: record.error.length
                addStyle(SpanStyle(color = colors.danger), 0, firstWord)
            },
            edge,
            color = colors.muted,
            style = DemoType.bodyMedium,
        )
    } else {
        Column(edge, verticalArrangement = Arrangement.spacedBy(DemoSpacing.inline)) {
            for (line in listOf(record.timingLine(), record.memoryLine())) {
                Text(line, color = colors.muted, style = DemoType.bodyMedium)
            }
            // on its own line, as a card's edge chip is (DemoCard), so the subtitle above keeps the row's width
            if (record.noText) EdgeChip("No text found", Modifier.align(Alignment.End))
        }
    }
}

private const val TITLE_LINES = 3

private const val SUBTITLE_LINES = 2

/** "Run 1 of 2 · page 12 of 200", or the opening before the first page is read. */
internal fun PdfProbeProgress?.line(): String =
    if (this == null) "Opening" else "Run $run of 2 · page $pagesDone of $pages"

/** The size, in decimal megabytes as the app's other sizes are, or that it is unknown. */
internal fun PdfProbeRecord.sizeLine(): String = megabytes(bytes) ?: "Unknown size"

/** What the file is: its pages, its characters and its size. */
internal fun PdfProbeRecord.summaryLine(): String =
    listOfNotNull(
        "${count(pages)} ${if (pages == 1) "page" else "pages"}",
        "${count(characters)} ${if (characters == 1) "character" else "characters"}",
        megabytes(bytes),
    ).joinToString(" · ")

/** How long reading took: the cold run, the warm one, the first page and the open. */
internal fun PdfProbeRecord.timingLine(): String =
    listOf(
        "First run ${ms(coldMillis)}" + if (firstInProcess) " (cold start)" else "",
        "Second run ${ms(warmMillis)}",
        "First page ${ms(firstPageMillis)}",
        "Open ${ms(openMillis)}",
        // a line breaks only between segments, never inside one
    ).joinToString(" · ") { it.replace(' ', NO_BREAK_CHAR) }

/** What reading cost in memory while the document was open; what stayed after it closed is in the results file. */
internal fun PdfProbeRecord.memoryLine(): String = "Memory ${signedMegabytes(openCostKb)} while open"

private const val NO_BREAK_CHAR = '\u00A0'

private const val NO_BREAK_SPACE = "\u00A0"

private fun ms(value: Long) = "${count(value)}${NO_BREAK_SPACE}ms"

private fun count(value: Number) = String.format(Locale.ROOT, "%,d", value)

private fun megabytes(bytes: Long): String? =
    if (bytes < 0) null else String.format(Locale.ROOT, "%.1f${NO_BREAK_SPACE}MB", bytes / BYTES_PER_MEGABYTE)

private fun signedMegabytes(kilobytes: Int) =
    String.format(Locale.ROOT, "%+.1f${NO_BREAK_SPACE}MB", kilobytes / KB_PER_MB)

/** Decimal, as the app's file sizes are (`Format.size`); memory below is binary, as the kB the platform reports. */
private const val BYTES_PER_MEGABYTE = 1_000_000.0

private const val KB_PER_MB = 1_024.0

private const val PDF_MIME_TYPE = "application/pdf"
