package com.suhel.llamabro.conversation

import com.suhel.llamabro.chat.Message
import com.suhel.llamabro.chat.ToolActivity
import com.suhel.llamabro.chat.ToolCall

/**
 * What a stretch of tool calls acted on, kept in code beside a compaction's summary so the summary need not list it.
 * Port of llama.cpp b13151 ui/lib/harness/src/trace: `activity.ts` and `collectToolActivity` in `phrasing.ts`, with
 * the harness's default resolver (llama-server's built-in tools by name). Checked case by case against upstream's
 * code by CompactionGoldenTest. Not ported: `pathUnder`, since a conversation here has no working directory and
 * upstream leaves a path as given without one.
 */
internal object ToolActivities {
    /** Commands an activity lists: the last ones run (`TOOL_ACTIVITY_MAX_COMMANDS`). */
    private const val MAX_COMMANDS = 10

    /** Longest command listed before it is cut with "..." (`TOOL_ACTIVITY_MAX_COMMAND_CHARS`). */
    private const val MAX_COMMAND_CHARS = 120

    /** Items a list shows before the rest is counted (`TOOL_ACTIVITY_MAX_LISTED`). */
    private const val MAX_LISTED = 40

    private const val CUT = "..."

    /** `TOOL_ARG_PATH_KEYS`: argument names a path can come under. */
    private val PATH_KEYS = listOf("path", "file_path", "filePath")

    /** JavaScript lists an object's keys that are whole numbers below this first, in number order. */
    private const val INDEX_KEY_LIMIT = 4294967295L
    private const val INDEX_KEY_MAX_DIGITS = 10

    /** `text.replace(/\s+/g, " ").trim()`. */
    private fun oneLine(text: String): String =
        buildString {
            var inSpace = false
            for (c in text) {
                if (ToolArgsReader.isJsSpace(c)) {
                    inSpace = true
                } else {
                    if (inSpace && isNotEmpty()) append(' ')
                    inSpace = false
                    append(c)
                }
            }
        }

    /** `mergeToolActivity`: one activity after another, e.g. what a compaction carried over and what came since. */
    fun merge(earlier: ToolActivity, later: ToolActivity): ToolActivity {
        val modified = (earlier.modified + later.modified).distinct()
        val tools = LinkedHashMap(earlier.tools)
        for ((name, n) in later.tools) tools[name] = (tools[name] ?: 0) + n
        return ToolActivity(
            modified = modified,
            read = (earlier.read + later.read).distinct().filter { it !in modified },
            searched = (earlier.searched + later.searched).distinct(),
            commands = (earlier.commands + later.commands).takeLast(MAX_COMMANDS),
            commandCount = earlier.commandCount + later.commandCount,
            tools = tools,
        )
    }

    private fun listed(items: List<String>): String {
        val shown = items.take(MAX_LISTED).joinToString(", ")
        val rest = items.size - MAX_LISTED
        return if (rest > 0) "$shown (+$rest more)" else shown
    }

    /** `inlineCode`: Markdown inline code, fenced by more backticks than any run of them inside it. */
    private fun inlineCode(text: String): String {
        var longest = 0
        var run = 0
        for (c in text) {
            run = if (c == '`') run + 1 else 0
            if (run > longest) longest = run
        }
        val fence = "`".repeat(longest + 1)
        val pad = if (text.startsWith('`') || text.endsWith('`')) " " else ""
        return "$fence$pad$text$pad$fence"
    }

    private fun shortCommand(command: String): String {
        val line = oneLine(command)
        return if (line.length > MAX_COMMAND_CHARS) line.substring(0, MAX_COMMAND_CHARS - CUT.length) + CUT else line
    }

    /** [key] as the number JavaScript orders it by, or null for a key it lists as first added. */
    private fun indexKey(key: String): Long? {
        val wholeNumber =
            key.isNotEmpty() && key.length <= INDEX_KEY_MAX_DIGITS && key.all { it in '0'..'9' } &&
                (key == "0" || key[0] != '0')
        return if (wholeNumber) key.toLong().takeIf { it < INDEX_KEY_LIMIT } else null
    }

    /** The entries in the order JavaScript lists an object's keys: number-like keys first, then as first added. */
    private fun jsOrder(tools: Map<String, Int>): List<Map.Entry<String, Int>> {
        val (indexed, named) = tools.entries.partition { indexKey(it.key) != null }
        return indexed.sortedBy { indexKey(it.key) } + named
    }

    /** `formatToolActivity`: the activity as a short list, one line a kind; empty when there was none. */
    fun format(a: ToolActivity): String {
        val lines = mutableListOf<String>()
        if (a.modified.isNotEmpty()) lines += "- Files modified: ${listed(a.modified)}"
        if (a.read.isNotEmpty()) lines += "- Files read: ${listed(a.read)}"
        if (a.searched.isNotEmpty()) lines += "- Searched: ${listed(a.searched)}"
        if (a.commands.isNotEmpty()) {
            val shown = a.commands.joinToString("; ") { inlineCode(shortCommand(it)) }
            val all = a.commandCount
            val label = if (a.commands.size < all) "Commands run (last ${a.commands.size} of $all)" else "Commands run"
            lines += "- $label: $shown"
        }
        val others = jsOrder(a.tools).map { (name, n) -> if (n > 1) "$name ×$n" else name }
        if (others.isNotEmpty()) lines += "- Other tools: ${listed(others)}"
        return if (lines.isEmpty()) "" else (listOf("Tool activity so far:") + lines).joinToString("\n")
    }

    /** What a run of calls acted on, gathered call by call. */
    private class Tally {
        private val modified = mutableListOf<String>()
        private val read = mutableListOf<String>()
        private val searched = mutableListOf<String>()
        private val commands = mutableListOf<String>()
        private var commandCount = 0
        private val tools = LinkedHashMap<String, Int>()

        fun activity() = ToolActivity(modified, read, searched, commands, commandCount, tools)

        /** llama-server's built-in tools (`--tools`) sort by what they do; every other tool is counted by name. */
        fun add(call: ToolCall) {
            val raw = call.argumentsJson
            val args by lazy { if (raw.isEmpty()) null else ToolArgsReader.parsePartial(raw) }
            // `toolCallPath`; an empty path counts as none
            val path by lazy {
                (ToolArgsReader.extractString(raw, PATH_KEYS) ?: ToolArgsReader.stringArg(args, "path"))
                    ?.takeIf { it.isNotEmpty() }
            }
            when (call.name) {
                "read_file" -> path?.let { read += it }

                "write_file", "edit_file" -> path?.let { modified += it }

                "grep_search" -> search(ToolArgsReader.stringArg(args, "pattern")) { path }

                "file_glob_search" -> {
                    search(ToolArgsReader.stringArg(args, "include")?.takeIf { it != "**" }) { path }
                }

                "exec_shell_command" -> {
                    commandCount++
                    (ToolArgsReader.stringArg(args, "command") ?: ToolArgsReader.extractString(raw, listOf("command")))
                        ?.takeIf { it.isNotEmpty() }
                        ?.let { commands += it }
                }

                else -> tools[call.name] = (tools[call.name] ?: 0) + 1
            }
        }

        /** A search of the working directory itself needs no "in". */
        private fun search(target: String?, path: () -> String?) {
            if (target == null) return
            val where = path()
            searched += if (where != null && where != ".") "'$target' in $where" else "'$target'"
        }
    }

    /** `collectToolActivity` with the harness's own resolver, after what [earlier] calls did. */
    fun collect(calls: List<ToolCall>, earlier: ToolActivity = ToolActivity()): ToolActivity =
        merge(earlier, Tally().apply { calls.forEach(::add) }.activity())

    /**
     * ui/apps/chat `toolActivityOf`: what the tool calls of [messages] acted on, after what the compaction node among
     * them recorded.
     */
    fun of(messages: List<Message>): ToolActivity =
        collect(
            messages.flatMap { (it as? Message.Assistant)?.toolCalls.orEmpty() },
            messages.firstNotNullOfOrNull { it as? Message.Compaction }?.toolActivity ?: ToolActivity(),
        )
}
