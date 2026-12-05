package com.suhel.llamabro.demo.ui.chat

import androidx.compose.runtime.Immutable
import com.suhel.llamabro.demo.chat.ChatModelState
import com.suhel.llamabro.demo.models.DownloadStatus
import com.suhel.llamabro.demo.models.Format
import com.suhel.llamabro.demo.text.UiText
import kotlin.math.roundToInt

/**
 * What the top bar shows: the model's name, and while it downloads the ring's fraction, the [share] that has arrived
 * ("42%") and the [timeLeft]; both are null while it isn't moving.
 */
@Immutable
data class ChatHeader(
    val name: String,
    val downloadFraction: Float?,
    val share: String? = null,
    val timeLeft: UiText? = null,
) {
    companion object {
        /** The top bar for model [name] in [model]'s state: a ring and its label while the model downloads. */
        fun of(name: String, model: ChatModelState): ChatHeader =
            when (val downloading = (model as? ChatModelState.Downloading)?.status) {
                is DownloadStatus.Downloading -> {
                    val fraction = fraction(downloading.bytesDone, downloading.bytesTotal)
                    ChatHeader(
                        name,
                        fraction,
                        "${(fraction * 100).roundToInt()}%",
                        downloading.etaSeconds?.let(Format::timeLeftAbout),
                    )
                }

                is DownloadStatus.Partial -> {
                    ChatHeader(name, fraction(downloading.bytesDone, downloading.bytesTotal))
                }

                else -> {
                    ChatHeader(name, null)
                }
            }

        private fun fraction(done: Long, total: Long): Float =
            if (total > 0) (done.toFloat() / total).coerceIn(0f, 1f) else 0f
    }
}
