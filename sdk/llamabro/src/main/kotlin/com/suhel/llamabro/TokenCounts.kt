package com.suhel.llamabro

import com.suhel.llamabro.chat.ChatRequest
import com.suhel.llamabro.internal.ChatJson
import com.suhel.llamabro.internal.ErrorMapping
import com.suhel.llamabro.internal.Media
import kotlinx.coroutines.flow.single
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/**
 * How many tokens [request]'s prompt takes, with its tools, its pictures and its clips
 * (`POST /v1/chat/completions/input_tokens`): what [chat] would report as the prompt's tokens. Nothing is generated. A
 * picture or clip is decoded for its size, which takes a moment, but not run through its encoder.
 *
 * [com.suhel.llamabro.conversation.Conversation.countTokens] counts what a conversation would send next.
 *
 * @throws LlamaBroException.InvalidRequest as [chat] does, for media the model can't read, and for a file that is
 *   missing or that llama.cpp can't decode.
 */
public suspend fun Model.countTokens(request: ChatRequest): Int {
    Media.checkMessages(info, request.messages)
    val encoded = ChatJson.encode(request, streamed = false)
    val reply = request(Endpoint.CountTokens, encoded.body, encoded.attachments)
    return ErrorMapping.readReply("token count") {
        Json
            .parseToJsonElement(reply.single())
            .jsonObject
            .getValue("input_tokens")
            .jsonPrimitive.int
    }
}
