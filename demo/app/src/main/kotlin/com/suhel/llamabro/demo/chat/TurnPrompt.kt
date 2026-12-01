package com.suhel.llamabro.demo.chat

import com.suhel.llamabro.LlamaBroException
import com.suhel.llamabro.Model
import com.suhel.llamabro.chat.ChatRequest
import com.suhel.llamabro.chat.Content
import com.suhel.llamabro.chat.Message
import com.suhel.llamabro.conversation.Conversation
import com.suhel.llamabro.countTokens

/**
 * What a turn sends: [question], to [conversation], with [options]. The count and the reply both use this one, so what
 * is counted is what is sent.
 */
internal class TurnPrompt(
    val conversation: Conversation,
    question: Message.User,
    val options: TurnOptions,
    /** Null for one that is never kept. */
    val madeFor: MadeFor? = null,
) {
    val text: String = question.content.filterIsInstance<Content.Text>().joinToString("") { it.text }
    val media: Array<Content> = question.content.filterNot { it is Content.Text }.toTypedArray()

    /** Whether one of its pictures or recordings can't be read by [model]: each is tried on its own. */
    suspend fun hasUnreadableMedia(model: Model): Boolean {
        val earlier =
            conversation.messages.value
                .filterIsInstance<Message.User>()
                .flatMap { it.content }
        return (earlier + media).filterNot { it is Content.Text }.any { one ->
            try {
                model.countTokens(ChatRequest { messages(Message.user(one)) })
                false
            } catch (expected: LlamaBroException.InvalidRequest) {
                true
            } catch (ignored: LlamaBroException) {
                // says nothing about the file
                false
            }
        }
    }
}
