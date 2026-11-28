package com.suhel.llamabro.demo.ui.debug

import androidx.compose.runtime.Composable
import androidx.core.net.toUri
import com.suhel.llamabro.demo.ui.preview.DemoScreenPreviews
import com.suhel.llamabro.demo.ui.preview.PreviewFrame

// The debug PDF screen with made-up results: a normal file, a scan, a long name, one that failed, one running and one
// waiting.

private val phone = PdfProbeDevice("17", 37, 13, "PdfRenderer")

private fun file(name: String, bytes: Long) = PdfProbeFile("content://documents/$name".toUri(), name, bytes)

private fun finished(file: PdfProbeFile, record: PdfProbeRecord) = PdfProbeRow.Finished(file, record)

private val paper = file("attention-is-all-you-need.pdf", 2_215_480)
private val scan = file("receipt-scan.pdf", 840_000)
private val long =
    file("Annual report 2024 - consolidated financial statements and notes (final, signed).pdf", 5_400_000)
private val locked = file("locked-statement.pdf", 120_300)

internal val samplePdfRows: List<PdfProbeRow> =
    listOf(
        finished(
            paper,
            PdfProbeRecord(
                name = paper.name,
                bytes = paper.bytes,
                pages = 15,
                items = 1_204,
                characters = 39_870,
                openMillis = 14,
                firstPageMillis = 38,
                coldMillis = 412,
                warmMillis = 96,
                firstInProcess = true,
                pssBefore = PssSample(180_000, 180_000),
                pssOpen = PssSample(205_000, 205_000),
                pssAfter = PssSample(183_000, 183_000),
            ),
        ),
        finished(
            scan,
            PdfProbeRecord(
                name = scan.name,
                bytes = scan.bytes,
                pages = 1,
                openMillis = 6,
                firstPageMillis = 21,
                coldMillis = 21,
                warmMillis = 9,
                pssBefore = PssSample(183_000, 183_000),
                pssOpen = PssSample(184_000, 184_000),
                pssAfter = PssSample(183_500, 183_500),
                noText = true,
            ),
        ),
        finished(
            long,
            PdfProbeRecord(
                name = long.name,
                bytes = long.bytes,
                pages = 212,
                items = 9_800,
                characters = 402_113,
                openMillis = 40,
                firstPageMillis = 55,
                coldMillis = 3_420,
                warmMillis = 3_100,
                pssBefore = PssSample(183_500, 183_500),
                pssOpen = PssSample(240_000, 240_000),
                pssAfter = PssSample(190_000, 190_000),
            ),
        ),
        finished(
            locked,
            PdfProbeRecord(
                locked.name,
                locked.bytes,
                error =
                    "Couldn't open this PDF: it needs a password, " +
                        "or uses a security scheme the reader doesn't support.",
            ),
        ),
        PdfProbeRow.Running(
            file("appliance-manual.pdf", 18_400_000),
            PdfProbeProgress(run = 1, pagesDone = 87, pages = 214),
        ),
        PdfProbeRow.Queued(file("magazine-page.pdf", 3_100_000)),
    )

@DemoScreenPreviews
@Composable
internal fun PdfProbePreview() {
    PreviewFrame { PdfProbeContent(phone, samplePdfRows, busy = true, pickStart = 0, onChoose = {}, onClose = {}) }
}

@DemoScreenPreviews
@Composable
internal fun PdfProbeEmptyPreview() {
    PreviewFrame { PdfProbeContent(phone, emptyList(), busy = false, pickStart = 0, onChoose = {}, onClose = {}) }
}
