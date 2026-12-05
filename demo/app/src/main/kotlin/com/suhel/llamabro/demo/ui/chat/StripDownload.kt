package com.suhel.llamabro.demo.ui.chat

import com.suhel.llamabro.demo.R
import com.suhel.llamabro.demo.models.Format
import com.suhel.llamabro.demo.text.UiText
import com.suhel.llamabro.demo.text.asUiText
import com.suhel.llamabro.demo.text.uiText

/** A download as its strip shows it: the ring's [fraction], the [words] beside it, and the [label] read aloud. */
data class StripDownload(val fraction: Float, val words: UiText?, val label: UiText) {
    companion object {
        /** The download in [header], null when there is none. One that isn't moving has its ring and no words. */
        fun of(header: ChatHeader): StripDownload? {
            val fraction = header.downloadFraction ?: return null
            val share =
                header.share?.asUiText() ?: return StripDownload(fraction, null, uiText(R.string.common_arriving))
            val downloading = uiText(R.string.common_downloading)
            return StripDownload(
                fraction,
                Format.dottedText(downloading, share),
                Format.dottedText(downloading, share, header.timeLeft),
            )
        }
    }
}
