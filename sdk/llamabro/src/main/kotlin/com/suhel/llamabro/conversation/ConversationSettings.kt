package com.suhel.llamabro.conversation

import com.suhel.llamabro.chat.RequestOptions

/**
 * What a [Conversation] reads from its [Conversation.Builder], copied once when the conversation is created
 * (D202): a builder an app kept can't change a running chat.
 */
internal class ConversationSettings(
    val defaults: RequestOptions,
    val maxTurns: Int,
    val preEncodeAfterReply: Boolean,
    val autoCompact: Boolean,
    val autoCompactBudgetPercent: Int,
    val tools: ToolRegistry,
)
