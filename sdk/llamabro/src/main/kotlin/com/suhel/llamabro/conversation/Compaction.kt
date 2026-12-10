package com.suhel.llamabro.conversation

import com.suhel.llamabro.chat.Content
import com.suhel.llamabro.chat.Message
import com.suhel.llamabro.chat.ToolCall
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject

/** Compaction constants, verbatim from llama.cpp b13151 ui/apps/chat/src/lib/constants/compaction.constants.ts. */
public object Compaction {
    /**
     * The instruction appended to the summary request. It leaves the files, searches and commands to the list a
     * compaction records in code ([Message.Compaction.toolActivity]), which the model reads after the summary.
     */
    public const val DEFAULT_PROMPT: String =
        "Summarize this conversation so it can continue seamlessly in a fresh context, for the assistant " +
            "that will resume it. If it opens with an earlier summary, carry over everything in it that " +
            "still holds. Use these sections, leaving out any that would be empty:\n" +
            "\n" +
            "## Goal\n" +
            "## Constraints and preferences\n" +
            "## Progress\n" +
            "### Done\n" +
            "### In progress\n" +
            "### Blocked\n" +
            "## Key decisions\n" +
            "## Next steps\n" +
            "## Critical context\n" +
            "\n" +
            "The files read and modified, the searches and the commands run are listed after the summary on " +
            "their own: do not list them, but say what was learned from the files that matter and what " +
            "changed in them. Be brief and concrete. Return ONLY the summary."

    /**
     * The most steps a compaction keeps as written: a user message, or an assistant message with its tool results.
     * It keeps fewer when they would take more than a fifth of the model's context.
     */
    public const val DEFAULT_PRESERVED_STEPS: Int = 10

    /**
     * Share of the model's context, in percent, a conversation may fill before it compacts itself
     * (`Conversation.Builder.autoCompactBudgetPercent`).
     */
    public const val DEFAULT_BUDGET_PERCENT: Int = 80

    internal const val SUMMARY_PLACEHOLDER: String = "{{SUMMARY}}"

    /** How the model sees a compaction node. */
    internal const val CONTEXT_TEMPLATE: String =
        "This conversation was compacted. Summary of the earlier " +
            "exchange:\n\n$SUMMARY_PLACEHOLDER"

    /** Characters a token takes on average, to size text no request has measured yet. */
    internal const val CHARS_PER_TOKEN: Int = 4

    /**
     * Share of the model's context the steps a compaction keeps as written may take: a step past it is summarised
     * too, however few steps there are.
     */
    internal const val RETAINED_CONTEXT_PERCENT: Int = 20

    /**
     * Steps a compaction keeps as written after the context overflowed a run: their sizes were guessed too low, so
     * all but the latest are summarised.
     */
    internal const val OVERFLOW_KEPT_STEPS: Int = 1

    internal const val PERCENT: Int = 100
}

/**
 * The calls of the last reply still without a result. A compaction closes that batch (D62), so the call would never
 * be approved or answered and the model would later see it without a result; ui/apps/chat never has such calls, since
 * its loop answers every call before the user can compact.
 */
internal fun unansweredToolCalls(history: List<Message>): List<ToolCall> = ToolBatch.of(history)?.unanswered.orEmpty()

/** Port of llama.cpp b13151 ui/apps/chat/src/lib/utils/compaction.ts, checked case by case by CompactionGoldenTest. */
internal object CompactionPlanner {
    /** ui/apps/chat `isPrefix`: what every request keeps first. */
    private fun isPrefix(m: Message) = m is Message.System

    /** ui/apps/chat `isBoundary`: a compaction node holding a summary (an empty one is an interrupted compaction). */
    private fun isBoundary(m: Message) = m is Message.Compaction && m.summary.isNotBlank()

    /** ui/apps/chat `stepStarts`: a step is a user message, or an assistant message with the tool results after it. */
    private fun stepStarts(messages: List<Message>): List<Int> =
        messages.indices.filter { i ->
            val m = messages[i]
            !(isPrefix(m) || m is Message.Compaction || m is Message.ToolResult)
        }

    /** Each step as an index range (a step runs until the next step starts, or the end). */
    fun steps(messages: List<Message>): List<IntRange> {
        val starts = stepStarts(messages)
        return starts.mapIndexed { k, start ->
            var end = if (k + 1 < starts.size) starts[k + 1] - 1 else messages.size - 1
            while (end > start && (isPrefix(messages[end]) || messages[end] is Message.Compaction)) end--
            start..end
        }
    }

    /**
     * ui/apps/chat `compactionCut`: where the summary request cuts the model view; null = nothing before the preserved
     * steps.
     */
    fun cutIndex(messages: List<Message>, preservedSteps: Int): Int? {
        val starts = stepStarts(messages)
        val folded = starts.size - preservedSteps
        if (folded < 1) return null
        return if (preservedSteps > 0) starts[folded] else messages.size
    }

    /** ui/apps/chat `sliceAtLastCompaction`: system prefix, framed summary, kept steps, everything after the node. */
    fun modelView(messages: List<Message>): List<Message> {
        val boundary = messages.indexOfLast { isBoundary(it) }
        if (boundary == -1) return messages
        val before = messages.subList(0, boundary)
        val node = messages[boundary] as Message.Compaction
        // the files and tools the summarised steps used follow the summary, as code recorded them
        val summary =
            listOf(node.summary, ToolActivities.format(node.toolActivity))
                .filter { it.isNotEmpty() }
                .joinToString("\n\n")
        // String.replace is literal, like ui/apps/chat's replacement function: `$&` in a summary stays as written.
        // The framed copy stays a compaction node (as in ui/apps/chat, where it keeps its type), so it is no step;
        // [forRequest] turns it into the user message the model reads. It keeps the node's tool activity, which the
        // next compaction of this view carries over.
        val framed = node.copy(summary = Compaction.CONTEXT_TEMPLATE.replace(Compaction.SUMMARY_PLACEHOLDER, summary))
        val steps = before.filter { !isPrefix(it) && it !is Message.Compaction }
        val starts = stepStarts(steps)
        val kept = minOf(node.keptSteps, starts.size)
        val from = if (kept > 0) starts[starts.size - kept] else steps.size
        return before.filter { isPrefix(it) } + framed + steps.subList(from, steps.size) +
            messages.subList(boundary + 1, messages.size)
    }

    /** A model view as request messages: the framed compaction node goes as a user message (its ui/apps/chat role). */
    fun forRequest(view: List<Message>): List<Message> =
        view.map { if (it is Message.Compaction) Message.user(it.summary) else it }

    /** ui/apps/chat `canCompactMessages`. */
    fun canCompact(messages: List<Message>, preservedSteps: Int): Boolean =
        cutIndex(modelView(messages), preservedSteps) != null

    /**
     * An assistant message's tool calls as ui/apps/chat stores them, the OpenAI shape as one JSON string, whose
     * length its estimate counts.
     */
    private fun storedToolCalls(calls: List<ToolCall>): String =
        buildJsonArray {
            for (call in calls) {
                add(
                    buildJsonObject {
                        put("id", call.id)
                        put("type", "function")
                        putJsonObject("function") {
                            put("name", call.name)
                            put("arguments", call.argumentsJson)
                        }
                    },
                )
            }
        }.toString()

    private fun chars(m: Message): Int =
        when (m) {
            is Message.System -> m.text.length

            // the text an attachment carries counts, media does not (ui/apps/chat `extraChars`)
            is Message.User -> m.content.sumOf { (it as? Content.Text)?.text?.length ?: 0 }

            is Message.Assistant -> {
                (m.content?.length ?: 0) + (m.reasoning?.length ?: 0) +
                    if (m.toolCalls.isEmpty()) 0 else storedToolCalls(m.toolCalls).length
            }

            is Message.ToolResult -> m.content.length

            is Message.Compaction -> m.summary.length
        }

    /** ui/apps/chat `estimateTokens`: roughly how many tokens text takes, for what no request has measured yet. */
    fun estimateTokens(messages: List<Message>): Int =
        (messages.sumOf(::chars) + Compaction.CHARS_PER_TOKEN - 1) / Compaction.CHARS_PER_TOKEN

    /**
     * ui/apps/chat `keptSteps`: how many of the latest steps a compaction of [view] keeps as written: at most
     * [maxSteps], and only as many as fit in [tailTokens] together, so a step too large for it is summarised too.
     * Without a token budget the steps alone count.
     */
    fun keptSteps(view: List<Message>, maxSteps: Int, tailTokens: Int?): Int {
        val starts = stepStarts(view)
        var kept = 0
        var tokens = 0
        for (i in starts.indices.reversed().take(maxSteps)) {
            tokens += estimateTokens(view.subList(starts[i], starts.getOrElse(i + 1) { view.size }))
            if (tailTokens != null && tokens > tailTokens) break
            kept++
        }
        return kept
    }

    /**
     * The steps a compaction of [view] keeps in a context of [contextSize] tokens (ui/apps/chat `stepsToKeep`): at
     * most [maxSteps], within the context's share for them.
     */
    fun stepsToKeep(view: List<Message>, maxSteps: Int, contextSize: Int): Int =
        keptSteps(view, maxSteps, contextSize * Compaction.RETAINED_CONTEXT_PERCENT / Compaction.PERCENT)

    /**
     * ui/apps/chat `overflowKeptSteps`: the steps a compaction keeps once the context overflowed a run: at most
     * [Compaction.OVERFLOW_KEPT_STEPS] of the [kept] the sizes allowed, so the summary reads a prefix an earlier
     * request fit, and none when [view] has no other step to summarise.
     */
    fun overflowKeptSteps(view: List<Message>, kept: Int): Int =
        maxOf(0, minOf(kept, Compaction.OVERFLOW_KEPT_STEPS, stepStarts(view).size - 1))

    /**
     * ui/apps/chat `compactionThreshold`: the context, in tokens, at which a conversation is compacted on its own: its
     * [budgetPercent] of the [contextSize], and no later than leaves room for a response of [maxTokens] (0 for no
     * limit). A [budgetPercent] outside 1 to 100 is refused when the conversation is built.
     */
    fun threshold(contextSize: Int, budgetPercent: Int, maxTokens: Int): Int {
        val budget = (contextSize.toLong() * budgetPercent / Compaction.PERCENT).toInt()
        return if (maxTokens in 1 until contextSize) minOf(budget, contextSize - maxTokens) else budget
    }
}
