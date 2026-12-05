package com.suhel.llamabro.demo.ui.chat

import androidx.compose.runtime.Immutable
import com.suhel.llamabro.demo.R
import com.suhel.llamabro.demo.text.UiText
import com.suhel.llamabro.demo.text.uiText
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/** What went wrong with something the person just did, in one plain [line]. A [dismissible] one has a ✕. */
@Immutable
data class ChatProblem(val line: UiText, val dismissible: Boolean = false)

/**
 * The plain line above the message bar: a picked photo can't be used, a message couldn't be stored, or a voice message
 * or dictation came to nothing. The next successful pick or send, or the next use of the mic, clears it.
 */
class ProblemLine {
    // the outcome of the person's actions, and their ✕: inputs
    private val _shown = MutableStateFlow<ChatProblem?>(null)
    val shown: StateFlow<ChatProblem?> = _shown.asStateFlow()

    fun show(line: UiText) {
        _shown.value = ChatProblem(line)
    }

    /** The system has no photo picker to open. No pick can clear this line, so it has its own way out. */
    fun photoPickerMissing() {
        _shown.value = ChatProblem(uiText(R.string.common_no_photo_picker), dismissible = true)
    }

    /** As [photoPickerMissing], for the system's file picker. */
    fun filePickerMissing() {
        _shown.value = ChatProblem(uiText(R.string.common_no_file_picker), dismissible = true)
    }

    fun clear() {
        _shown.value = null
    }

    /** The person's ✕: closes a dismissible line, and leaves one that came in its place as the ✕ was tapped. */
    fun dismiss() = _shown.update { shown -> shown?.takeUnless { it.dismissible } }
}
