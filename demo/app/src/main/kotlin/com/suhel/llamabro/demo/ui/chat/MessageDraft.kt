package com.suhel.llamabro.demo.ui.chat

import androidx.compose.runtime.Immutable
import androidx.compose.runtime.State
import androidx.compose.runtime.mutableStateOf
import androidx.lifecycle.SavedStateHandle
import com.suhel.llamabro.demo.chat.ChatEngine
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.launch

/** The message bar's text and what is attached to it, apart from the list so typing never touches the messages. */
@Immutable
data class ComposerDraft(val text: String = "", val attachments: List<String> = emptyList(), val editing: Int? = null)

/**
 * The message bar's draft: its text, its pictures and the message it edits, kept in [savedState] so it outlives the
 * process, and the pictures' files, which are deleted once no draft and no send holds them.
 *
 * The draft is snapshot state, written in the keystroke's own call: the text field's value never waits on a coroutine
 * (a derived flow would hand the field an old value and lose or reorder typing).
 */
internal class MessageDraft(
    private val savedState: SavedStateHandle,
    /** Whether a draft picture's file is still there; a restored draft drops the names whose file is gone. */
    pictureExists: (String) -> Boolean,
    /** Deletes draft pictures (removed from the bar, or left with a draft nobody sent). */
    private val discardImages: suspend (List<String>) -> Unit,
    /** The chat screen's scope: a picture's save is awaited there. */
    private val scope: CoroutineScope,
    /** The app's scope: work that must finish after the chat is gone (deleting a draft's pictures). */
    private val background: CoroutineScope,
    private val problem: ProblemLine,
) {
    private val draft = mutableStateOf(restored(pictureExists))
    private val lock = Any()

    val state: State<ComposerDraft> = draft

    val value: ComposerDraft get() = draft.value

    // the pictures of a send under way are the send's until it ends: whatever empties the bar meanwhile keeps them
    val sending = Sending(inBar = { draft.value.attachments }, discard = { background.launch { discardImages(it) } })

    private fun restored(pictureExists: (String) -> Boolean): ComposerDraft {
        val saved = savedState.get<ArrayList<String>>(IMAGES_KEY).orEmpty()
        val kept = saved.filter(pictureExists)
        if (kept.size != saved.size) {
            savedState[IMAGES_KEY] = ArrayList(kept)
            problem.show("A photo in your draft is gone.")
        }
        return ComposerDraft(
            text = savedState.get<String>(TEXT_KEY).orEmpty(),
            attachments = kept,
            editing = savedState.get<Int>(EDITING_KEY),
        )
    }

    /**
     * Applies [change] atomically (two photo picks can finish together), saves the result and returns the draft as it
     * was before.
     */
    fun update(change: (ComposerDraft) -> ComposerDraft): ComposerDraft =
        synchronized(lock) {
            val before = draft.value
            val after = change(before)
            if (after != before) {
                draft.value = after
                savedState[TEXT_KEY] = after.text
                savedState[IMAGES_KEY] = ArrayList(after.attachments)
                savedState[EDITING_KEY] = after.editing
            }
            before
        }

    /** Applies [change] and deletes the pictures it dropped, but not those a send under way carries. */
    fun replace(change: (ComposerDraft) -> ComposerDraft) {
        val before = update(change)
        val dropped = sending.notCarried(before.attachments - draft.value.attachments.toSet())
        // on the app's scope: closing the chat must not leave the file behind
        if (dropped.isNotEmpty()) background.launch { discardImages(dropped) }
    }

    /** Attaches the picture [save] stores; at most [ChatEngine.MAX_IMAGES], and never while a message is edited. */
    fun attach(save: suspend () -> String) {
        if (!draft.value.canTakePhoto()) return
        // saved on the app's scope: a chat closed during the save deletes the picture rather than lose it
        // undispatched: a save that needs no wait attaches at once, as the person picked it
        val saving = background.async(start = CoroutineStart.UNDISPATCHED) { runCatching { save() } }
        scope.launch {
            val saved =
                try {
                    saving.await()
                } catch (e: CancellationException) {
                    background.launch { saving.await().onSuccess { discardImages(listOf(it)) } }
                    throw e
                }
            val name =
                saved.getOrElse {
                    if (it is CancellationException) throw it
                    problem.show("That photo couldn't be opened.")
                    return@launch
                }
            // two picks can race past the limit: the draft decides, atomically, whether this one fits
            val before = update { if (it.canTakePhoto()) it.copy(attachments = it.attachments + name) else it }
            if (before.canTakePhoto()) problem.clear() else background.launch { discardImages(listOf(name)) }
        }
    }

    private fun ComposerDraft.canTakePhoto() = attachments.size < ChatEngine.MAX_IMAGES && editing == null

    /**
     * The bar is gone: the pictures of a draft nobody sent are deleted; a send under way keeps its own, and deletes
     * those it didn't store when it ends.
     */
    fun close() {
        val left = sending.notCarried(draft.value.attachments, closing = true)
        if (left.isNotEmpty()) background.launch { discardImages(left) }
    }

    private companion object {
        const val TEXT_KEY = "draft.text"
        const val IMAGES_KEY = "draft.images"
        const val EDITING_KEY = "draft.editing"
    }
}
