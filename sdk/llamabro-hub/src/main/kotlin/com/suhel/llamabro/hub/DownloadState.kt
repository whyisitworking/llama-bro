package com.suhel.llamabro.hub

import com.suhel.llamabro.DownloadProgress

/** The locally known state of a selected Hub download. */
public sealed interface DownloadState {
    /** No selected files or partial transfer are known locally. */
    public data object Absent : DownloadState

    /**
     * Some selected bytes are present, but the download is incomplete.
     *
     * @property bytesDone bytes of the selection already on disk.
     * @property bytesTotal bytes of the whole selection.
     */
    public data class Partial internal constructor(public val bytesDone: Long, public val bytesTotal: Long) :
        DownloadState

    /**
     * A transfer is currently running in this process.
     *
     * @property progress the transfer's latest report.
     */
    public data class Downloading internal constructor(public val progress: DownloadProgress) : DownloadState

    /** All selected files are present locally. */
    public data object Complete : DownloadState

    /** The last transfer ended with [error]. */
    public data class Failed internal constructor(public val error: HubException) : DownloadState
}
