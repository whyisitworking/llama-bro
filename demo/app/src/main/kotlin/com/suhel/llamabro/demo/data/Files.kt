package com.suhel.llamabro.demo.data

import java.io.File

/**
 * Runs [write] into this file; when it fails, the part already written is deleted and the failure goes on, so a full
 * disk or a picture that can't be encoded leaves nothing for the sweep to find.
 */
internal inline fun File.writeWholeOrNothing(write: (File) -> Unit) {
    var written = false
    try {
        write(this)
        written = true
    } finally {
        if (!written) delete()
    }
}
