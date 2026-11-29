package com.suhel.llamabro

import com.suhel.llamabro.chat.ChatRequest
import com.suhel.llamabro.chat.Content
import com.suhel.llamabro.chat.Message
import com.suhel.llamabro.chat.ReasoningFormat
import com.suhel.llamabro.chat.ResponseFormat
import com.suhel.llamabro.chat.Tool
import com.suhel.llamabro.chat.ToolCall
import com.suhel.llamabro.chat.ToolChoice
import com.suhel.llamabro.internal.ChatJson
import com.suhel.llamabro.spi.EngineAttachment
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ChatJsonTest {
    private fun body(r: ChatRequest) = Json.parseToJsonElement(ChatJson.encode(r).body) as JsonObject

    @Test
    fun nullSamplingFieldsOmitted() {
        val b = body(ChatRequest { messages(Message.user("hi")) })
        for (k in listOf(
            "temperature",
            "top_k",
            "top_p",
            "min_p",
            "presence_penalty",
            "frequency_penalty",
            "repeat_penalty",
            "repeat_last_n",
            "seed",
            "samplers",
            "max_tokens",
            "tools",
            "tool_choice",
            "parallel_tool_calls",
            "response_format",
            "stop",
            "reasoning_format",
            "reasoning_budget_tokens",
            "chat_template_kwargs",
        )) {
            assertFalse(k, b.containsKey(k))
        }
        assertEquals("true", b["stream"].toString())
        assertEquals("true", b["return_progress"].toString())
        assertEquals("""{"include_usage":true}""", b["stream_options"].toString())
        assertEquals("""[{"role":"user","content":"hi"}]""", b["messages"].toString())
    }

    @Test
    fun imageBecomesAPlaceholderWithItsAttachment() {
        val encoded =
            ChatJson.encode(
                ChatRequest { messages(Message.user(Content.Text("what?"), Content.Image(byteArrayOf(1, 2, 3)))) },
            )
        val body = Json.parseToJsonElement(encoded.body) as JsonObject
        val parts = body["messages"]!!.jsonArray[0].jsonObject["content"]!!.jsonArray
        assertEquals("""{"type":"text","text":"what?"}""", parts[0].toString())
        // D84: the native side writes the data URL in place of the placeholder
        assertEquals("""{"type":"image_url","image_url":{"url":"lb-attachment:0"}}""", parts[1].toString())
        val a = encoded.attachments.single() as EngineAttachment.Bytes
        assertEquals("0", a.name)
        assertEquals("image/jpeg", a.mime)
        assertTrue(a.bytes.contentEquals(byteArrayOf(1, 2, 3)))
    }

    @Test
    fun userTextWithThePlaceholderIsLeftAsText() {
        val body =
            body(ChatRequest { messages(Message.user(Content.Text("lb-attachment:0"), Content.Image(byteArrayOf(1)))) })
        val parts = body["messages"]!!.jsonArray[0].jsonObject["content"]!!.jsonArray
        assertEquals("""{"type":"text","text":"lb-attachment:0"}""", parts[0].toString())
    }

    @Test
    fun samplersFieldSentWhenSet() {
        val b =
            body(
                ChatRequest {
                    messages(Message.user("hi"))
                    sampling {
                        samplers = listOf("top_k", "temperature")
                        temperature =
                            0.7f
                        maxTokens = 32
                        seed = 5
                    }
                },
            )
        assertEquals("""["top_k","temperature"]""", b["samplers"].toString())
        assertEquals("0.7", b["temperature"].toString())
        assertEquals("32", b["max_tokens"].toString())
        assertEquals("5", b["seed"].toString())
    }

    @Test
    fun extraMergedLast() {
        val b =
            body(
                ChatRequest {
                    messages(Message.user("hi"))
                    sampling { temperature = 0.5f }
                    extra =
                        """{"temperature":0.1,"n_probs":3}"""
                },
            )
        assertEquals("0.1", b["temperature"].toString())
        assertEquals("3", b["n_probs"].toString())
    }

    @Test
    fun toolsReasoningAndFormatFields() {
        val b =
            body(
                ChatRequest {
                    messages(
                        Message.system("sys"),
                        Message.user("weather?"),
                        Message.Assistant(
                            content = null,
                            reasoning = "think",
                            toolCalls = listOf(ToolCall("c1", "get_weather", """{"city":"Paris"}""")),
                        ),
                        Message.ToolResult("c1", "sunny"),
                    )
                    tools(
                        Tool.function(
                            "get_weather",
                            "Weather",
                            """{"type":"object","properties":{"city":{"type":"string"}}}""",
                        ),
                    )
                    toolChoice = ToolChoice.Function("get_weather")
                    parallelToolCalls = false
                    responseFormat = ResponseFormat.JsonSchema("""{"type":"object"}""", name = "x")
                    reasoning {
                        format = ReasoningFormat.DeepSeek
                        budgetTokens = 64
                        enableThinking = false
                    }
                    stop("END")
                },
            )
        val m = b["messages"]!!.jsonArray
        assertEquals("""{"role":"system","content":"sys"}""", m[0].toString())
        assertEquals(
            """{"role":"assistant","reasoning_content":"think","tool_calls":[{"id":"c1","type":"function","function":{"name":"get_weather","arguments":"{\"city\":\"Paris\"}"}}]}""",
            m[2].toString(),
        )
        assertEquals("""{"role":"tool","tool_call_id":"c1","content":"sunny"}""", m[3].toString())
        assertEquals(
            """[{"type":"function","function":{"name":"get_weather","description":"Weather","parameters":{"type":"object","properties":{"city":{"type":"string"}}}}}]""",
            b["tools"].toString(),
        )
        assertEquals("""{"type":"function","function":{"name":"get_weather"}}""", b["tool_choice"].toString())
        assertEquals("false", b["parallel_tool_calls"].toString())
        assertEquals(
            """{"type":"json_schema","json_schema":{"name":"x","schema":{"type":"object"}}}""",
            b["response_format"].toString(),
        )
        assertEquals("\"deepseek\"", b["reasoning_format"].toString())
        assertEquals("64", b["reasoning_budget_tokens"].toString())
        assertEquals("""{"enable_thinking":false}""", b["chat_template_kwargs"].toString())
        assertEquals("""["END"]""", b["stop"].toString())
    }

    @Test
    fun aSchemaNameThatIsNotTextIsNoName() {
        for (name in listOf("null", "7", "{}")) {
            val o =
                Json.parseToJsonElement(
                    """{"response_format":{"type":"json_schema","json_schema":{"name":$name,"schema":{"type":"object"}}}}""",
                ) as JsonObject
            val format = ChatJson.parseOptions(o, null).responseFormat as ResponseFormat.JsonSchema
            assertNull(name, format.name)
        }
    }
}
