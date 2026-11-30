package com.suhel.llamabro.demo.ui.chat

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * The message bar's one send at a time, typed or voice, and the draft pictures it carries. From the moment the send
 * takes them until it ends they are the send's: nothing that empties the bar meanwhile (Back, a starter, an edit, a
 * picture removed) deletes the files the stored message is about to name. When it ends, those of them nobody holds
 * are deleted: the ones past the four a message takes, and the ones the bar dropped that the send didn't store (a
 * stored one has left the draft folder, where deleting finds nothing). A send runs to its end even when its screen is
 * left: the person sent the message, and only the send knows whether its pictures and recording are the message's now.
 */
class Sending(
    /** The pictures in the bar now. */
    private val inBar: () -> List<String>,
    /** Deletes draft pictures. */
    private val discard: (List<String>) -> Unit,
) {
    private val lock = Mutex()
    private val guard = Any()
    private var carried: List<String> = emptyList()

    /** The bar is gone: its draft is no one's, so the send under way deletes what it carried when it ends. */
    private var closed = false

    /**
     * Starts [send], which takes [pictures], in [scope]; false when another send is under way, or the bar is gone with
     * its pictures and recording. UNDISPATCHED runs the body even in a cancelled scope, so a send that took the lock
     * always ends and lets it go.
     */
    fun start(scope: CoroutineScope, pictures: List<String>, send: suspend () -> Unit): Boolean {
        if (!lock.tryLock()) return false
        val gone =
            synchronized(guard) {
                if (!closed) carried = pictures
                closed
            }
        if (gone) {
            lock.unlock()
            return false
        }
        scope.launch(start = CoroutineStart.UNDISPATCHED) {
            withContext(NonCancellable) {
                try {
                    send()
                } finally {
                    end()
                }
            }
        }
        return true
    }

    /** Waits for the send under way, if any, to end. */
    suspend fun join() = lock.withLock { }

    /** Ends the send, deleting what it carried that nobody holds now. */
    private fun end() {
        val gone =
            synchronized(guard) {
                val bar = if (closed) emptySet() else inBar().toSet()
                carried.filterNot { it in bar }.also { carried = emptyList() }
            }
        lock.unlock()
        if (gone.isNotEmpty()) discard(gone)
    }

    /**
     * [names] less the pictures the send under way carries: what may be deleted now. With [closing] the bar is going,
     * and the send deletes what it carried itself when it ends.
     */
    fun notCarried(names: List<String>, closing: Boolean = false): List<String> =
        synchronized(guard) {
            if (closing) closed = true
            names.filterNot { it in carried }
        }
}
