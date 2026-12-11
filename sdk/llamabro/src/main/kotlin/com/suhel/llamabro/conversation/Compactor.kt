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
     * Why a compaction runs, which decides what it shows and keeps (tools/ui `compactBranch` and its callers).
     * @property streams whether the summary streams to the caller as the operation's reply.
     * @property preEncodes whether the shortened history is pre-encoded afterwards, since no request follows at once.
     * @property afterOverflow whether a request just overflowed the context, so fewer steps stay as written.
     */
    enum class Why(val streams: Boolean, val preEncodes: Boolean, val afterOverflow: Boolean) {
        /** The app called `compact()`. */
        Asked(streams = true, preEncodes = true, afterOverflow = false),

        /** The conversation is at its budget, before a request that follows at once. */
        BeforeRequest(streams = false, preEncodes = false, afterOverflow = false),

        /** The conversation is at its budget after a run ended with an answer. */
        AfterRun(streams = false, preEncodes = true, afterOverflow = false),

        /** A request did not fit the context; the run goes on from the summary. */
        Overflow(streams = false, preEncodes = false, afterOverflow = true),
    }

    /**
     * The steps a compaction of [view] keeps as written (tools/ui `stepsToKeep`): at most [preservedSteps], and only
     * as many as fit in the context's share for them; after an overflow, at most the latest.
     */
    private fun stepsToKeep(view: List<Message>, preservedSteps: Int, why: Why): Int {
        val kept = CompactionPlanner.stepsToKeep(view, preservedSteps, model.info.contextSize)
        return if (why.afterOverflow) CompactionPlanner.overflowKeptSteps(view, kept) else kept
    }

    /**
     * Whether a compaction keeping at most [preservedSteps] has anything to summarise and nothing unanswered to
     * drop.
     */
    fun canCompact(preservedSteps: Int, why: Why = Why.Asked): Boolean {
        val view = CompactionPlanner.modelView(history())
        return CompactionPlanner.cutIndex(view, stepsToKeep(view, preservedSteps, why)) != null &&
            unansweredToolCalls(history()).isEmpty()
    }

    /**
     * The compaction itself, inside an operation; only one the app [Why.Asked] for streams its summary to [out].
     * Returns whether a node was appended: a blank summary is none (tools/ui rolls it back).
     */
    suspend fun compact(out: FlowCollector<ChatEvent>, preservedSteps: Int, instruction: String, why: Why): Boolean {
        val unanswered = unansweredToolCalls(history())
        check(unanswered.isEmpty()) {
            "can't compact: tool calls ${unanswered.map { it.id }} have no result; approve, deny or answer them first"
        }
        val source = CompactionPlanner.modelView(history())
        val kept = stepsToKeep(source, preservedSteps, why)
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
                        if (why.streams) out.emit(ev)
                    }

                    is ChatEvent.Done -> done = ev

                    else -> {
                        if (why.streams) out.emit(ev)
                    }
                }
            }
        } finally {
            onCompletionId(null)
        }
        val d = checkNotNull(done)
        // a summary the output limit cut is no summary (tools/ui COMPACTION.FINISH_CUT): roll back
        if (d.reason == FinishReason.Length) throw LlamaBroException.CompactionTruncated()
        val summarised = summary.isNotBlank()
        if (summarised) {
            // what the summarised calls acted on stays beside the summary, after what the node before it recorded
            append(Message.Compaction(summary.toString(), kept, ToolActivities.of(source.subList(0, cut))))
            if (why.preEncodes) preEncoder.start(requestMessages(CompactionPlanner.modelView(history())))
        }
        if (why.streams) out.emit(d)
        return summarised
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
