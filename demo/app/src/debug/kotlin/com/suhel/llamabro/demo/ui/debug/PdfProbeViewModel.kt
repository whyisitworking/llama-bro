package com.suhel.llamabro.demo.ui.debug

import android.app.Application
import android.content.ContentResolver
import android.net.Uri
import android.provider.OpenableColumns
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.suhel.llamabro.demo.library.currentPdfReadPath
import com.suhel.llamabro.demo.library.currentSExtension
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import java.io.File

/** The debug PDF screen's state: the device, and the session that measures what is picked. */
class PdfProbeViewModel(application: Application) : AndroidViewModel(application) {
    private val resolver: ContentResolver = application.contentResolver
    private val path = currentPdfReadPath()
    val device: PdfProbeDevice = PdfProbeDevice.of(path, currentSExtension())

    private val session =
        PdfProbeSession(
            describe = resolver::describe,
            runner = PdfProbeRunner(PlatformPdfText.create(resolver, path)),
            store = PdfProbeStore(File(application.filesDir, PdfProbeStore.FOLDER)),
            device = device,
        )

    val rows: StateFlow<List<PdfProbeRow>> = session.rows

    /** Above zero while a pick is being measured. */
    val picks: StateFlow<Int> = session.picks

    /** Where the current pick's rows begin in [rows]. */
    val pickStart: StateFlow<Int> = session.pickStart

    fun probe(uris: List<Uri>) {
        // the scope runs this at once on the main thread, so the pick counts before the first suspension
        viewModelScope.launch { session.run(uris) }
    }
}

/** What a document provider says about [uri]: its display name and size, with the last path segment as the fallback. */
private fun ContentResolver.describe(uri: Uri): PdfProbeFile {
    query(uri, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)?.use { cursor ->
        if (cursor.moveToFirst()) {
            val name = cursor.getString(0)
            val bytes = if (cursor.isNull(1)) UNKNOWN_SIZE else cursor.getLong(1)
            return PdfProbeFile(uri, name ?: uri.lastPathSegment ?: "document", bytes)
        }
    }
    return PdfProbeFile(uri, uri.lastPathSegment ?: "document", UNKNOWN_SIZE)
}
