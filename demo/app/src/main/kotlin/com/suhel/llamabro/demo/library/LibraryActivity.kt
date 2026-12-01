package com.suhel.llamabro.demo.library

import com.suhel.llamabro.rag.IngestProgress

/** A file to import: its [id] (its URI) and its own [name]. */
data class QueuedFile(val id: String, val name: String)

/** An import or a rebuild under way, and its latest [step] (null before the first). */
sealed interface LibraryWork {
    val step: IngestProgress?

    /** [file] being read ([reading], page by page, for a PDF), cut, embedded and then committed. */
    data class Import(
        val file: QueuedFile,
        override val step: IngestProgress? = null,
        val stop: Stop = Stop.Possible,
        val reading: PagesRead? = null,
    ) : LibraryWork {
        /** Whether the import can be stopped: not twice, and not once its last batch of passages is embedded. */
        enum class Stop { Possible, Asked, TooLate }
    }

    data class Rebuild(override val step: IngestProgress? = null) : LibraryWork
}

/** A file that was not added, and why; it stays until dismissed, or until the file is added again. */
data class ImportFailure(val id: String, val name: String, val reason: Reason) {
    enum class Reason {
        Unsupported,
        TooLarge,
        NoText,
        Unreadable,
        PdfTooLarge,
        PdfNoText,
        PdfProtected,
        NoPdfReader,
        RebuildRunning,
        NeedsRebuild,
        NoMemory,
        Other,
    }
}

/**
 * What the library is doing, as one value so that its parts change together: the [work] under way, the files
 * [waiting] their turn in order, and the [failures].
 */
data class LibraryActivity(
    val work: LibraryWork? = null,
    val waiting: List<QueuedFile> = emptyList(),
    val failures: List<ImportFailure> = emptyList(),
)
