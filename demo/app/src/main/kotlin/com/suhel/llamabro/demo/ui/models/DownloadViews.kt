package com.suhel.llamabro.demo.ui.models

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.ui.platform.LocalResources
import com.suhel.llamabro.demo.R
import com.suhel.llamabro.demo.designsystem.patterns.models.DownloadStage
import com.suhel.llamabro.demo.designsystem.patterns.models.DownloadView
import com.suhel.llamabro.demo.models.DownloadStatus
import com.suhel.llamabro.demo.models.Format
import com.suhel.llamabro.demo.models.ModelLibrary
import com.suhel.llamabro.demo.models.Names
import com.suhel.llamabro.demo.runtime.Limits
import com.suhel.llamabro.demo.text.UiText
import com.suhel.llamabro.demo.text.asUiText
import com.suhel.llamabro.demo.text.resolve
import com.suhel.llamabro.demo.text.uiText
import com.suhel.llamabro.hub.HfModel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged

/** The name of the download that runs while [key] waits its turn, as the row says it; null when none does. */
internal fun ModelLibrary.aheadOf(key: HfModel): Flow<String?> =
    combine(running, records) { running, records ->
        running?.takeIf { it != key }?.let { ModelEntry.downloading(it, records[it]).name }
    }.distinctUntilChanged()

/**
 * A download as the ring panel shows it, with its [detail] in the app's words, which [view] says in the phone's
 * language (D264). A stopped download that kept bytes says why it stopped and then the bytes it [kept].
 */
@Immutable
data class DownloadLine(
    val stage: DownloadStage,
    val quant: String,
    val fraction: Float,
    val detail: UiText,
    val kept: UiText? = null,
) {
    /**
     * The panel's line, [resolve] saying each part: [detail], and after a stop the bytes [kept], the reason's own
     * full stop dropped so the line reads as one ("The connection dropped · 310 of 739 MB kept").
     */
    fun text(resolve: (UiText) -> String): String =
        kept?.let { resolve(Format.dottedText(resolve(detail).removeSuffix(".").asUiText(), it)) } ?: resolve(detail)
}

/** The design system's panel for this line, in the phone's language. */
@Composable
@ReadOnlyComposable
fun DownloadLine.view(): DownloadView {
    val resources = LocalResources.current
    return DownloadView(stage, quant, fraction, text { it.resolve(resources) })
}

/** A download as the ring panel shows it, on a row and on the card (docs/design/models-page.md §3, §4). */
object DownloadViews {
    /**
     * [key]'s download in [status]: the quant is the key's own ("Q4_K_M", never a tier). The total is [totalOf]'s:
     * [recordBytes], the whole size the person chose it with, else the hub's total, so the line says "of 3.4 GB" from
     * the first frame after a restart and never switches between the two. A download waiting its
     * turn names the one [ahead] of it. Null once the model is on the phone.
     */
    fun of(key: HfModel, status: DownloadStatus, recordBytes: Long?, ahead: String? = null): DownloadLine? {
        val quant = key.tag.orEmpty()
        return when (status) {
            is DownloadStatus.Downloading -> {
                val total = totalOf(status, recordBytes)
                DownloadLine(
                    DownloadStage.Downloading,
                    quant,
                    fraction(status.bytesDone, total),
                    Format.dottedText(
                        total?.let { Format.arrivedText(status.bytesDone, it) },
                        status.etaSeconds?.let(Format::timeLeftLine),
                    ),
                )
            }

            is DownloadStatus.Partial -> {
                val total = totalOf(status, recordBytes)
                DownloadLine(
                    DownloadStage.Paused,
                    quant,
                    fraction(status.bytesDone, total),
                    Format.dottedText(total?.let { Format.arrivedText(status.bytesDone, it) }),
                )
            }

            is DownloadStatus.Failed -> {
                // the bytes kept, with the ring frozen at them, so a stopped download says what a Try again
                // resumes from
                val total = totalOf(status, recordBytes)
                DownloadLine(
                    DownloadStage.Stopped,
                    quant,
                    fraction(status.bytesDone, total),
                    Limits.forDownload(status).line,
                    total?.takeIf { status.bytesDone > 0 }?.let {
                        uiText(R.string.models_download_kept, Format.arrivedText(status.bytesDone, it))
                    },
                )
            }

            DownloadStatus.Absent -> {
                DownloadLine(
                    DownloadStage.Waiting,
                    quant,
                    0f,
                    ahead?.let { uiText(R.string.models_download_after, it) }
                        ?: uiText(R.string.models_download_waiting),
                )
            }

            DownloadStatus.Complete -> {
                null
            }
        }
    }

    /**
     * The whole download's size, in one order everywhere (the row's line, the card's state line and its panel): the
     * size the person chose it with ([recordBytes]: the record's, else the row's own), then the hub's total.
     */
    fun totalOf(status: DownloadStatus, recordBytes: Long?): Long? =
        recordBytes?.takeIf { it > 0 } ?: when (status) {
            is DownloadStatus.Downloading -> status.bytesTotal
            is DownloadStatus.Partial -> status.bytesTotal
            is DownloadStatus.Failed -> status.bytesTotal
            else -> 0L
        }.takeIf { it > 0 }

    /**
     * What a ✕ on [key]'s download asks, on a row and on the card; null when it cancels at once. One that [stopped]
     * always asks, as its ✕ removes it. Any other asks past [CANCEL_ASKS_BYTES] arrived: "Gemma 3 4B: 0.9 of 3.4 GB has
     * arrived. Cancelling deletes it.", in the one progress string ([Format.arrivedText]), or, with no total known, what
     * arrived alone ("420 MB has arrived."), so the question is never skipped.
     */
    fun question(key: HfModel, status: DownloadStatus, recordBytes: Long?, stopped: Boolean): CancelQuestion? {
        val name = Names.of(key)
        if (stopped) return CancelQuestion(key, removing(name, arrivedOf(status) > 0), stopped = true)
        val done = arrivedOf(status).takeIf { it > CANCEL_ASKS_BYTES } ?: return null
        val arrived = totalOf(status, recordBytes)?.let { Format.arrivedText(done, it) } ?: Format.sizeText(done)
        return CancelQuestion(key, uiText(R.string.models_cancel_arrived, name, arrived), stopped = false)
    }

    /** What removing the stopped download of [name] deletes: the part that has [arrived], if any has. */
    fun removing(name: String, arrived: Boolean): UiText =
        uiText(if (arrived) R.string.models_remove_part_arrived else R.string.models_remove_nothing_arrived, name)

    /** The bytes a download has on the phone, in any state. */
    fun arrivedOf(status: DownloadStatus): Long =
        when (status) {
            is DownloadStatus.Downloading -> status.bytesDone
            is DownloadStatus.Partial -> status.bytesDone
            is DownloadStatus.Failed -> status.bytesDone
            else -> 0L
        }

    private fun fraction(done: Long, total: Long?): Float =
        if (total == null) 0f else (done.toFloat() / total).coerceIn(0f, 1f)

    /** How much may arrive before a ✕ asks. */
    private const val CANCEL_ASKS_BYTES = 300_000_000L
}
