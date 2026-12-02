package com.suhel.llamabro.demo.data

import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** A lock for each name while something holds or waits for it; a name nobody wants keeps none. */
internal class DocumentLocks {
    private class Entry {
        val mutex = Mutex()
        var wanted = 0
    }

    private val entries = HashMap<String, Entry>()

    suspend fun <T> holding(name: String, block: suspend () -> T): T {
        val entry = synchronized(entries) { entries.getOrPut(name, ::Entry).also { it.wanted++ } }
        try {
            return entry.mutex.withLock { block() }
        } finally {
            synchronized(entries) { if (--entry.wanted == 0) entries.remove(name) }
        }
    }
}
