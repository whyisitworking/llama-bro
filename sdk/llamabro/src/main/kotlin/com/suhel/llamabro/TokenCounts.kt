package com.suhel.llamabro

import com.suhel.llamabro.chat.ChatRequest
import com.suhel.llamabro.internal.ChatJson
import com.suhel.llamabro.internal.ErrorMapping
import com.suhel.llamabro.internal.Media
import kotlinx.coroutines.flow.single
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put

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

/**
 * How many tokens [text] takes with the model's tokenizer (`POST /tokenize`, as tools/ui's TokenizeService counts a
 * part of the context): the text alone, with no chat template and no special tokens. It reads only the tokenizer.
 */
internal suspend fun Model.tokenCount(text: String): Int {
    val reply = request(Endpoint.Tokenize, buildJsonObject { put("content", text) }.toString(), emptyList())
    return ErrorMapping.readReply("token count") {
        Json
            .parseToJsonElement(reply.single())
            .jsonObject
            .getValue("tokens")
            .jsonArray.size
    }
}
