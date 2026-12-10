package com.suhel.llamabro.chat

/**
 * What the tool calls a compaction summarised acted on, recorded in code so the summary cannot lose it
 * ([D272](https://github.com/whyisitworking/llama-bro/blob/main/docs/decisions.md#d272)). The model reads it after
 * the summary. llama-server's built-in tools sort into files, searches and commands by their names; every other tool
 * is counted by name in [tools].
 * @property modified paths written or edited, in the order first touched.
 * @property read paths read and not modified.
 * @property searched searches, e.g. `'TODO' in src`.
 * @property commands the last commands run, oldest first.
 * @property commandCount the commands run in all, the ones no longer listed included.
 * @property tools calls of every other tool, by name.
 */
public data class ToolActivity(
    public val modified: List<String> = emptyList(),
    public val read: List<String> = emptyList(),
    public val searched: List<String> = emptyList(),
    public val commands: List<String> = emptyList(),
    public val commandCount: Int = 0,
    public val tools: Map<String, Int> = emptyMap(),
)
