package com.suhel.llamabro.conversation

import com.suhel.llamabro.FakeEngine
import com.suhel.llamabro.Model
import com.suhel.llamabro.ModelSource
import com.suhel.llamabro.Replies
import com.suhel.llamabro.chatBodies
import com.suhel.llamabro.conversation
import com.suhel.llamabro.restoreConversation
import com.suhel.llamabro.script
import com.suhel.llamabro.testLlamaBro
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

/** A conversation's settings are fixed when it is created; a builder kept by the app can't change it (D202). */
class ConversationSettingsTest {
    private val schema = """{"type":"object","properties":{}}"""

    private suspend fun setup(): Pair<FakeEngine, Model> {
        val engine = FakeEngine()
        val model = testLlamaBro(engine).loadModel(ModelSource.file("/m.gguf"))
        engine.model.script(Replies.text("ok"))
        return engine to model
    }

    private fun toolNames(body: String): List<String> =
        ((Json.parseToJsonElement(body) as JsonObject)["tools"] as JsonArray).map {
            (((it as JsonObject)["function"]) as JsonObject)["name"].toString().trim('"')
        }

    @Test
    fun aLeakedBuilderThrowsAndTheConversationKeepsItsSettings() =
        runTest {
            val (engine, model) = setup()
            lateinit var leaked: Conversation.Builder
            val chat =
                model.conversation {
                    leaked = this
                    maxTurns = 1
                    tool("kept", "d", schema) { "r" }
                }
            assertThrows(IllegalStateException::class.java) { leaked.tool("late", "d", schema) { "r" } }
            assertThrows(IllegalStateException::class.java) { leaked.maxTurns = 3 }
            assertThrows(IllegalStateException::class.java) { leaked.defaults { stop("END") } }
            assertThrows(IllegalStateException::class.java) { leaked.autoCompact = true }
            assertThrows(IllegalStateException::class.java) { leaked.preEncodeAfterReply = true }
            chat.send("hi").collect()
            assertEquals(listOf("kept"), toolNames(engine.model.chatBodies.single()))
            val saved = Json.parseToJsonElement(chat.toJson()) as JsonObject
            assertEquals("1", ((saved["settings"] as JsonObject)["max_turns"]).toString())
        }

    @Test
    fun aMaxTurnsBelowOneIsRejected() =
        runTest {
            val (_, model) = setup()
            val e = assertThrows(IllegalArgumentException::class.java) { model.conversation { maxTurns = 0 } }
            assertEquals("maxTurns must be at least 1, was 0", e.message)
        }

    @Test
    fun restoreRegistersToolsAfterTheSavedSettings() =
        runTest {
            val (engine, model) = setup()
            val json = model.conversation { maxTurns = 7 }.toJson()
            val chat = model.restoreConversation(json) { tool("again", "d", schema) { "r" } }
            chat.send("hi").collect()
            assertEquals(listOf("again"), toolNames(engine.model.chatBodies.single()))
            val saved = Json.parseToJsonElement(chat.toJson()) as JsonObject
            assertEquals("7", ((saved["settings"] as JsonObject)["max_turns"]).toString())
        }
}
