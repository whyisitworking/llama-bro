package com.suhel.llamabro.demo.ui.chat

import androidx.compose.runtime.Immutable
import com.suhel.llamabro.demo.chat.ReplyReport
import com.suhel.llamabro.demo.chat.ReplyReporter
import com.suhel.llamabro.demo.data.MessageKind
import com.suhel.llamabro.demo.data.StoredMessage
import com.suhel.llamabro.hub.HfModel
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** A reply's report being written: its [note] so far, whether it is on its way, and whether the last try [failed]. */
@Immutable
data class ReportStep(
    val position: Int,
    val note: String = "",
    val sending: Boolean = false,
    val failed: Boolean = false,
)

/**
 * Reporting a reply to the developer from the reply's menu (D265). A step opens for one reply ([start]); the person
 * may write a note, and [send] posts the reply, the message before it and the model's name through [reporter]. A
 * report on its way cannot be sent again, a failure keeps the step and its note for another try, and a success closes
 * the step and calls [onSent]. It lives with the chat's view model, so a rotation keeps the step and its note.
 */
class ReplyReports(
    private val scope: CoroutineScope,
    private val reporter: ReplyReporter?,
    private val messages: () -> List<StoredMessage>,
    private val onSent: () -> Unit,
) {
    // the person's own step and note: inputs
    private val _step = MutableStateFlow<ReportStep?>(null)
    val step: StateFlow<ReportStep?> = _step.asStateFlow()

    /** Whether a reply can be reported here; false where no reporter is wired (most tests). */
    val available: Boolean get() = reporter != null

    fun start(position: Int) {
        if (reporter != null) _step.value = ReportStep(position)
    }

    fun edit(note: String) {
        _step.update { it?.copy(note = note) }
    }

    fun close() {
        _step.value = null
    }

    /** Sends the open step's report; [onDone] runs when it arrived, after the step closed. */
    fun send(onDone: () -> Unit = {}) {
        val sender = reporter ?: return
        val current = _step.value ?: return
        if (current.sending) return
        val report = reportOf(current)
        if (report == null) {
            close() // the reply is gone (a regenerate took it)
            return
        }
        _step.value = current.copy(sending = true, failed = false)
        scope.launch {
            if (sender.send(report)) {
                close()
                onSent()
                onDone()
            } else {
                _step.update { it?.copy(sending = false, failed = true) }
            }
        }
    }

    private fun reportOf(step: ReportStep): ReplyReport? {
        val all = messages()
        val reply = all.firstOrNull { it.position == step.position && it.kind == MessageKind.Assistant } ?: return null
        // the message just before the reply, skipping a model switch's line; empty when that is not a question
        val before =
            all
                .filter { it.position < reply.position && it.kind != MessageKind.Switch }
                .maxByOrNull { it.position }
                ?.takeIf { it.kind == MessageKind.User }
        val model = reply.modelKey?.let { runCatching { HfModel.parse(it) }.getOrNull() }
        return ReplyReport(reply.text, before?.text.orEmpty(), model?.repo.orEmpty(), model?.tag.orEmpty(), step.note)
    }
}
