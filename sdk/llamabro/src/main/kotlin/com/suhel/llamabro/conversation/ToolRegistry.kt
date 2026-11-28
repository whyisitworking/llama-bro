package com.suhel.llamabro.conversation

import com.suhel.llamabro.chat.Tool
import com.suhel.llamabro.chat.ToolCall

/**
 * The tools a [Conversation] was created with: sent with every request; those with a handler run automatically. It is
 * fixed when the conversation is created, so it needs no lock (D202).
 */
internal class ToolRegistry(private val entries: Map<String, Entry>) {
    /**
     * [requiresApproval]: a call waits for `approve` or `deny` before the handler runs (D62). The handler takes the
     * whole call, so a typed tool (llamabro-typed) can decode the raw arguments and see the call's id.
     */
    class Entry(val tool: Tool, val handler: (suspend (ToolCall) -> String)?, val requiresApproval: Boolean)

    val tools: List<Tool> = entries.values.map { it.tool }

    /** The registered tool and handler, or null for a name the app never registered (an unknown tool, D62). */
    fun entry(name: String): Entry? = entries[name]
}
