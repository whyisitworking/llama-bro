package com.suhel.llamabro.demo.ui.models

import androidx.compose.runtime.Immutable
import com.suhel.llamabro.demo.models.Format
import com.suhel.llamabro.demo.models.LibraryModel
import com.suhel.llamabro.demo.models.ModelLibrary
import com.suhel.llamabro.hub.HfModel
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/** What removing [model] asks first, with every word of it. */
@Immutable
sealed interface RemoveQuestion {
    val model: LibraryModel
    val title: String
    val text: String
    val confirmLabel: String

    /** Names the model and what removing it frees; its size too ([oneOfSeveral]) when the phone has others of it. */
    data class Remove(override val model: LibraryModel, val oneOfSeveral: Boolean = false) : RemoveQuestion {
        override val title get() = "Remove ${named(model, oneOfSeveral)}?"
        override val text get() = "This frees ${Format.size(model.totalBytes)}. You can get it again from Hugging Face."
        override val confirmLabel get() = "Remove"
    }

    /** [model] is being served (docs/design/server.md §3): the delete would wait for serving to end. */
    data class StopServing(override val model: LibraryModel, val oneOfSeveral: Boolean = false) : RemoveQuestion {
        override val title get() = "Stop serving ${named(model, oneOfSeveral)} to delete it?"
        override val text get() =
            "Computers on the Wi-Fi using it lose their connection. Deleting it frees " +
                "${Format.size(model.totalBytes)}."
        override val confirmLabel get() = "Stop and delete"
    }
}

private fun named(model: LibraryModel, oneOfSeveral: Boolean): String =
    keepSizeWithName(listOfNotNull(model.name, model.key.tag.takeIf { oneOfSeveral }).joinToString(" "))

/**
 * Removing a model from the phone, as the Models page's swipe and the card's Remove do it: asked first, and only the
 * file the question names is deleted. A model being served asks to stop serving, also when serving began after the
 * question was asked: a delete while it serves would wait for serving to end, with every request on hold meanwhile. A
 * confirmed removal runs in [scope]; one that couldn't stop the download's work is said through [onProblem].
 */
class ModelRemoval(
    private val models: ModelLibrary,
    private val scope: CoroutineScope,
    /** The models on the phone, to know whether the one asked about is one of several sizes. */
    private val onPhone: () -> List<LibraryModel>,
    /** The model server mode serves, or null. */
    private val served: () -> HfModel?,
    /** Stops server mode, releasing its model. */
    private val stopServing: suspend () -> Unit,
    private val onProblem: (Problem) -> Unit,
) {
    // user input: the removal asked for, answered by its confirm or Cancel
    private val questionInput = MutableStateFlow<RemoveQuestion?>(null)

    /** The question a removal asks; null while none is asked. */
    val question: StateFlow<RemoveQuestion?> = questionInput.asStateFlow()

    fun ask(model: LibraryModel) {
        questionInput.value = questionOf(model)
    }

    fun dismiss() {
        questionInput.value = null
    }

    fun confirm() {
        val asked = questionInput.value ?: return
        val now = questionOf(asked.model)
        if (asked is RemoveQuestion.Remove && now is RemoveQuestion.StopServing) {
            questionInput.value = now
            return
        }
        questionInput.value = null
        scope.launch {
            // only the model the question named: by now another may be served in its place
            if (served() == asked.model.key) stopServing()
            if (!models.remove(asked.model.key)) {
                onProblem(Problem("Couldn't remove ${asked.model.name}.", "Try again."))
            }
        }
    }

    private fun questionOf(model: LibraryModel): RemoveQuestion {
        val several = onPhone().count { it.key.repo.equals(model.key.repo, ignoreCase = true) } > 1
        return if (served() == model.key) {
            RemoveQuestion.StopServing(model, several)
        } else {
            RemoveQuestion.Remove(model, several)
        }
    }
}
