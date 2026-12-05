package com.suhel.llamabro.demo.ui.models

import androidx.compose.runtime.Immutable
import com.suhel.llamabro.demo.R
import com.suhel.llamabro.demo.models.Format
import com.suhel.llamabro.demo.models.LibraryModel
import com.suhel.llamabro.demo.models.ModelRemover
import com.suhel.llamabro.demo.text.UiText
import com.suhel.llamabro.demo.text.uiText
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/** What removing [model] asks first, with every word of it. */
@Immutable
sealed interface RemoveQuestion {
    val model: LibraryModel
    val title: UiText
    val text: UiText
    val confirmLabel: UiText

    /** Names the model and what removing it frees; its size too ([oneOfSeveral]) when the phone has others of it. */
    data class Remove(override val model: LibraryModel, val oneOfSeveral: Boolean = false) : RemoveQuestion {
        override val title get() = uiText(R.string.models_remove_title, named(model, oneOfSeveral))
        override val text get() = uiText(R.string.models_remove_frees, Format.sizeText(model.totalBytes))
        override val confirmLabel get() = uiText(R.string.common_remove)
    }

    /** [model] is being served (docs/design/server.md §3): its removal would wait for serving to end. */
    data class StopServing(override val model: LibraryModel, val oneOfSeveral: Boolean = false) : RemoveQuestion {
        override val title get() = uiText(R.string.models_stop_serving_title, named(model, oneOfSeveral))
        override val text get() = uiText(R.string.models_stop_serving_frees, Format.sizeText(model.totalBytes))
        override val confirmLabel get() = uiText(R.string.models_stop_and_remove)
    }
}

private fun named(model: LibraryModel, oneOfSeveral: Boolean): String =
    keepSizeWithName(listOfNotNull(model.name, model.key.tag.takeIf { oneOfSeveral }).joinToString(" "))

/** The line for a removal that failed. */
internal fun LibraryModel.couldntRemove() =
    Problem(uiText(R.string.models_could_not_remove, name), uiText(R.string.common_try_again_sentence))

/**
 * The question before a removal, as the Models page's swipe and the card's Remove ask it: only the file it names is
 * deleted. A model being served asks to stop serving, also when serving began after the question was asked or
 * answered: a removal while it serves would wait for serving to end, with every request on hold meanwhile. [remover]
 * does what was agreed to, whether or not the screen stays; [scope], the screen's, only waits to ask again.
 */
class ModelRemoval(
    private val remover: ModelRemover,
    private val scope: CoroutineScope,
    /** The models on the phone, to know whether the one asked about is one of several sizes. */
    private val onPhone: () -> List<LibraryModel>,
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
        val agreedToStop = asked is RemoveQuestion.StopServing
        if (!agreedToStop && remover.isServed(asked.model)) {
            ask(asked.model)
            return
        }
        questionInput.value = null
        val done = remover.remove(asked.model, mayStopServing = agreedToStop)
        scope.launch {
            // a question asked since is the one the person is answering
            if (!done.await()) questionInput.compareAndSet(null, questionOf(asked.model))
        }
    }

    private fun questionOf(model: LibraryModel): RemoveQuestion {
        val several = onPhone().count { it.key.repo.equals(model.key.repo, ignoreCase = true) } > 1
        return if (remover.isServed(model)) {
            RemoveQuestion.StopServing(model, several)
        } else {
            RemoveQuestion.Remove(model, several)
        }
    }
}
