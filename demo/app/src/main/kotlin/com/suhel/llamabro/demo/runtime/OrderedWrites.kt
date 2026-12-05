package com.suhel.llamabro.demo.runtime

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/**
 * Runs a screen's saves on [scope], which outlives the screen, one after another in the order they were asked for
 * (F228). Saves launched as separate jobs on a scope with several threads can land in any order, so two quick choices
 * of one setting could leave the first one saved. A save that fails doesn't stop the ones after it.
 */
class OrderedWrites(private val scope: CoroutineScope) {
    private var last: Job? = null

    /** Runs [write] once every write asked for before it has ended; the job ends when [write] does. */
    @Synchronized
    fun launch(write: suspend () -> Unit): Job {
        val before = last
        return scope
            .launch {
                before?.join()
                write()
            }.also { last = it }
    }
}
