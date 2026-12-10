package com.suhel.llamabro.conversation

import com.suhel.llamabro.LlamaBroException
import com.suhel.llamabro.Model
import com.suhel.llamabro.chat.ChatEvent
import com.suhel.llamabro.chat.ChatRequest
import com.suhel.llamabro.chat.FinishReason
import com.suhel.llamabro.chat.Message
import com.suhel.llamabro.chat.RequestOptions
import com.suhel.llamabro.chatInternal
import kotlinx.coroutines.flow.FlowCollector

/**
 * A [Conversation]'s compaction, ported from tools/ui (stores/chat/index.svelte.ts): it summarises the history before
 * the last steps with a request cut from the chat's own, so the server reuses its cached prefix. The conversation
 * keeps the history and the one-operation-at-a-time rule; this runs inside one operation.
 *
 * @param history the conversation's history now.
 * @param append adds the [Message.Compaction] to the history.
 * @param requestMessages what is sent for a model view of the history (see [CompactionPlanner.forRequest]).
 * @param request builds the chat request from those messages and the options.
 * @param onCompletionId reports the summary request's completion id, and null once it ended.
 */
internal class Compactor(
    private val model: Model,
    private val settings: ConversationSettings,
    private val history: () -> List<Message>,
    private val append: (Message) -> Unit,
    private val requestMessages: (List<Message>) -> List<Message>,
    private val request: (List<Message>, RequestOptions) -> ChatRequest,
    private val onCompletionId: (String?) -> Unit,
    private val preEncoder: PreEncoder,
) {
    /**
     * The steps a compaction of [view] keeps as written (tools/ui `stepsToKeep`): at most [preservedSteps], and only
     * as many as fit in the context's share for them.
     */
    private fun stepsToKeep(view: List<Message>, preservedSteps: Int): Int =
        CompactionPlanner.stepsToKeep(view, preservedSteps, model.info.contextSize)

    /**
     * Whether a compaction keeping at most [preservedSteps] has anything to summarise and nothing unanswered to
     * drop.
     */
    fun canCompact(preservedSteps: Int): Boolean {
        val view = CompactionPlanner.modelView(history())
        return CompactionPlanner.cutIndex(view, stepsToKeep(view, preservedSteps)) != null &&
            unansweredToolCalls(history()).isEmpty()
    }

    /** The compaction itself, inside an operation; [streamSummary] false keeps the summary out of [out]. */
    suspend fun compact(
        out: FlowCollector<ChatEvent>,
        preservedSteps: Int,
        instruction: String,
        streamSummary: Boolean,
    ) {
        val unanswered = unansweredToolCalls(history())
        check(unanswered.isEmpty()) {
            "can't compact: tool calls ${unanswered.map { it.id }} have no result; approve, deny or answer them first"
        }
        val source = CompactionPlanner.modelView(history())
        val kept = stepsToKeep(source, preservedSteps)
        val cut =
            CompactionPlanner.cutIndex(source, kept)
                ?: error("nothing to compact: no step before the $kept kept ones")
        // the request the chat sends, cut before the preserved steps, plus the instruction as a user message
        val req = request(requestMessages(source.subList(0, cut)) + Message.user(instruction), options())
        val summary = StringBuilder()
        var done: ChatEvent.Done? = null
        try {
            model.chatInternal(req) { onCompletionId(it) }.collect { ev ->
                when (ev) {
                    is ChatEvent.ContentDelta -> {
                        summary.append(ev.delta)
                        if (streamSummary) out.emit(ev)
                    }

                    is ChatEvent.Done -> done = ev

                    else -> {
                        if (streamSummary) out.emit(ev)
                    }
                }
            }
        } finally {
            onCompletionId(null)
        }
        val d = checkNotNull(done)
        // a summary the output limit cut is no summary (tools/ui COMPACTION.FINISH_CUT): roll back
        if (d.reason == FinishReason.Length) throw LlamaBroException.CompactionTruncated()
        if (summary.isNotBlank()) {
            // what the summarised calls acted on stays beside the summary, after what the node before it recorded
            append(Message.Compaction(summary.toString(), kept, ToolActivities.of(source.subList(0, cut))))
            if (streamSummary) preEncoder.start(requestMessages(CompactionPlanner.modelView(history())))
        }
        if (streamSummary) out.emit(d)
    }

    /**
     * The summary request (tools/ui sends it like a chat request): the chat's tools, sampling, reasoning and
     * `extra`, which shape the prompt or the sampler; not its format, stop words or tool choice, which would
     * constrain a free-text summary.
     */
    private fun options(): RequestOptions =
        settings.defaults.let { d ->
            RequestOptions {
                sampling = d.sampling
                reasoning = d.reasoning
                extra = d.extra
            }
        }
}
