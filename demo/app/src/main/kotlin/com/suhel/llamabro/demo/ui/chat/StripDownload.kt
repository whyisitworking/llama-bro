package com.suhel.llamabro.demo.ui.chat

/** A download as its strip shows it: the ring's [fraction], the [words] beside it, and the [label] read aloud. */
data class StripDownload(val fraction: Float, val words: String?, val label: String) {
    companion object {
        /** The download in [header], null when there is none. One that isn't moving has its ring and no words. */
        fun of(header: ChatHeader): StripDownload? {
            val fraction = header.downloadFraction ?: return null
            val progress = header.downloadLabel ?: return StripDownload(fraction, null, "Arriving")
            return StripDownload(
                fraction,
                "Downloading · ${progress.substringBefore(" ·")}",
                "Downloading · $progress",
            )
        }
    }
}
