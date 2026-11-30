package com.suhel.llamabro.demo.models

import com.suhel.llamabro.hub.HfModel
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/**
 * Removes models from the phone in the app's [scope]: a removal that has begun ends, with serving stopped and the file
 * gone, though the screen that asked has closed.
 */
class ModelRemover(
    private val models: ModelLibrary,
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO),
    /** The model server mode serves, or null (docs/design/server.md §3). */
    private val served: () -> HfModel? = { null },
    /** Stops server mode, releasing its model. */
    private val stopServing: suspend () -> Unit = {},
) {
    // an action's outcome, kept here because the screen that asked may have closed
    private val failedRemoval = MutableStateFlow<LibraryModel?>(null)

    /** The last model that couldn't be removed, until it is closed ([dismissFailure]) or tried again. */
    val failed: StateFlow<LibraryModel?> = failedRemoval.asStateFlow()

    fun isServed(model: LibraryModel): Boolean = served() == model.key

    /**
     * Removes [model], and first stops serving it when the person agreed to that ([mayStopServing]). When they didn't
     * and it is being served by now, nothing is done and the answer is false.
     */
    fun remove(model: LibraryModel, mayStopServing: Boolean): Deferred<Boolean> =
        scope.async {
            val serving = isServed(model)
            if (serving && !mayStopServing) return@async false
            failedRemoval.update { failed -> failed?.takeUnless { it.key == model.key } }
            val removed =
                attempt {
                    if (serving) stopServing()
                    models.remove(model.key)
                }
            if (removed != true) failedRemoval.value = model
            true
        }

    fun dismissFailure() {
        failedRemoval.value = null
    }
}
