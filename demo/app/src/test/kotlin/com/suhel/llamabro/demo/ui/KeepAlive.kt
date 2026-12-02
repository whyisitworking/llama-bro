package com.suhel.llamabro.demo.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestDispatcher
import kotlinx.coroutines.test.resetMain
import java.util.concurrent.locks.LockSupport

/**
 * The screens' state is derived with `stateIn(WhileSubscribed)`, so it only runs while something collects, as in the
 * app. A test holds a collector the way a screen would, then reads `.value`.
 */
fun <T> StateFlow<T>.keepAlive(scope: CoroutineScope): StateFlow<T> {
    scope.launch { collect { } }
    return this
}

/**
 * Clears this view model as the app does when its screen goes: its scope is cancelled, then `onCleared` runs. Only a
 * store can do both. Clearing twice would run `onCleared` again, so one already cleared (its scope has ended) is left.
 */
fun ViewModel.clear() {
    if (!viewModelScope.isActive) return
    val store = ViewModelStore()
    val cleared = this
    ViewModelProvider.create(store, viewModelFactory { initializer<ViewModel> { cleared } })[ViewModel::class]
    store.clear()
}

/**
 * Clears every one of [viewModels] ([clear]), waits for their scopes to end, then resets Main and fails with what
 * clearing threw. A cancelled coroutine winding down on an IO thread resumes onto Main, which for a standard [main]
 * queues on its scheduler that nothing runs once the test has returned; so this runs that queue until every scope has
 * ended. Main is never swapped meanwhile: setting it while an IO thread dispatches onto it fails ("Dispatchers.Main is
 * used concurrently with setting it"), and resetting it while a scope still winds down leaves that scope's last resume
 * with no Main, failing whichever test runs next. Only a scope that never ends has Main reset under it: that fails
 * this test, and the next one needs its own Main.
 */
@OptIn(ExperimentalCoroutinesApi::class)
fun shutDown(main: TestDispatcher, viewModels: Collection<ViewModel>) {
    val jobs = viewModels.mapNotNull { it.viewModelScope.coroutineContext[Job] }
    try {
        val clears = viewModels.map { runCatching { it.clear() } }
        val failures = (clears + runCatching { awaitEnd(main, jobs) }).mapNotNull { it.exceptionOrNull() }
        failures.firstOrNull()?.let { first ->
            failures.drop(1).forEach(first::addSuppressed)
            throw first
        }
    } finally {
        Dispatchers.resetMain()
    }
}

/**
 * [shutDown], then [rest] of the teardown (a host, a hub, scopes) whatever the view models' end was: a failure of
 * either is thrown, the other's added to it, so one teardown that fails never leaves the next test the rest.
 */
fun shutDown(main: TestDispatcher, viewModels: Collection<ViewModel>, rest: () -> Unit) {
    AutoCloseable(rest).use { shutDown(main, viewModels) }
}

@OptIn(ExperimentalCoroutinesApi::class)
private fun awaitEnd(main: TestDispatcher, jobs: List<Job>) {
    val deadline = System.nanoTime() + SHUT_DOWN_NANOS
    while (jobs.any { !it.isCompleted }) {
        main.scheduler.runCurrent()
        check(System.nanoTime() < deadline) { "a view model's scope was still running 5 s after its cancel" }
        LockSupport.parkNanos(POLL_NANOS)
    }
    main.scheduler.runCurrent()
}

private const val SHUT_DOWN_NANOS = 5_000_000_000L
private const val POLL_NANOS = 1_000_000L
