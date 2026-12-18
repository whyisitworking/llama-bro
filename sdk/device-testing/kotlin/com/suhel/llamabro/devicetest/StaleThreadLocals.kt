package com.suhel.llamabro.devicetest

/**
 * Makes the calling thread's map of thread-locals drop its stale entries: values whose thread-local is gone but which
 * the map still holds until it next cleans up. kotlinx.coroutines leaves such an entry on the main thread when a
 * coroutine Compose started is cancelled while suspended, and its value can hold a finished test's activity, which
 * StrictMode's activity count then charges to the next test class (F242, D287). Filling the map past its size limit
 * makes it rehash, and a rehash drops every stale entry; the fill is removed again. Public API only.
 */
object StaleThreadLocals {
    // the map starts at 16 slots and grows by doubling: this many entries make it rehash several times over
    private const val FILL = 4_096

    fun drop() {
        val fill = List(FILL) { ThreadLocal<Unit>() }
        fill.forEach { it.set(Unit) }
        fill.forEach { it.remove() }
    }
}
