package com.suhel.llamabro.sample

import android.app.ActivityManager
import android.os.SystemClock
import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.suhel.llamabro.LlamaBro
import com.suhel.llamabro.Model
import com.suhel.llamabro.ModelSource
import com.suhel.llamabro.chat
import com.suhel.llamabro.chat.ChatEvent
import com.suhel.llamabro.chat.ChatRequest
import com.suhel.llamabro.chat.Message
import com.suhel.llamabro.conversation
import com.suhel.llamabro.conversation.Conversation
import com.suhel.llamabro.devicetest.StrictGuardRule
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.util.concurrent.atomic.AtomicLong

/**
 * What the demo's chat titles cost (D220; a measurement, not a gate). The title's request and prompt are the demo's
 * (`ChatTitles.kt`, b12979's `ui/`), the model is loaded as the demo loads it, with its image reader, and the turns
 * have thinking off. They are greedy, so the reply to title is the same in every case; the title's sampling is the
 * model's own, as in the demo. One case per run, so each starts from a fresh process: the prompt cache in memory would
 * otherwise give the second case the first one's chat.
 *
 * - `without`: a first exchange, then the next reply.
 * - `with`: the exchange, the title to its end, then the next reply.
 * - `during`: the exchange, a title cancelled [DURING_MILLIS] after it starts, and the next reply sent at once, as the
 *   demo cancels one when a message is sent.
 * - `quality`: a title for each of [EXCHANGES], whose replies are fixed text.
 *
 * Runs only when asked, through `am instrument` (Gradle's connected tests uninstall the app and its models), with
 * `titleCase`, `titleModel` and `titleProjector` (files in the app's filesDir), and `titleLong` for a long first
 * exchange. Lines go to logcat under "Titles" and to filesDir/titles.log.
 */
@RunWith(AndroidJUnit4::class)
class TitleDeviceTest {
    @get:Rule(order = Int.MIN_VALUE)
    val strict = StrictGuardRule()

    private val args = InstrumentationRegistry.getArguments()
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val llama = LlamaBro.create(context)
    private val long = args.getString("titleLong") == "true"

    private fun log(line: String) {
        val text = "${args.getString(
            "titleCase",
        )} ${args.getString("titleModel")} ${if (long) "long" else "short"}: $line"
        Log.i("Titles", text)
        File(context.filesDir, "titles.log").appendText(text + "\n")
    }

    @Test fun measuresTheCase() =
        runBlocking {
            val case = args.getString("titleCase")
            assumeTrue("a measurement: pass titleCase, titleModel and titleProjector", case != null)
            val projector = File(context.filesDir, requireNotNull(args.getString("titleProjector"))).path
            val source =
                ModelSource.file(File(context.filesDir, requireNotNull(args.getString("titleModel"))).path) {
                    mmproj = projector
                }
            val lowest = AtomicLong(available())
            val watch =
                CoroutineScope(Dispatchers.Default).launch {
                    while (isActive) {
                        lowest.updateAndGet { minOf(it, available()) }
                        delay(MEMORY_MILLIS)
                    }
                }
            val before = available()
            val model = llama.loadModel(source)
            try {
                log("on ${model.loadReport.device.name}, context ${model.info.contextSize}")
                if (case == "quality") quality(model) else turns(model, requireNotNull(case))
                // the process's own peak, and the phone's: the NPU's buffers may not be counted in the first
                val peak = File("/proc/self/status").readLines().first { it.startsWith("VmHWM") }
                log("${peak.replace(Regex("\\s+"), " ")}, available MiB: $before before, ${lowest.get()} lowest")
            } finally {
                watch.cancelAndJoin()
                model.closeAndJoin()
            }
        }

    private suspend fun turns(model: Model, case: String) {
        val chat = model.conversation()
        val question = if (long) NOTES + "\n\nExplain what matters most in these notes and why." else SHORT
        val first = timed("first reply", chat.turn(question))
        when (case) {
            "with" -> {
                val title = timed("title", model.chat(titleRequest(question, first.text)))
                log("title \"${title.text.trim()}\"")
            }

            "during" -> {
                val title =
                    CoroutineScope(Dispatchers.Default).launch {
                        timed("title (cancelled)", model.chat(titleRequest(question, first.text)))
                    }
                delay(DURING_MILLIS)
                check(title.isActive) { "the title had already ended: this case measured nothing" }
                title.cancel()
            }

            else -> check(case == "without") { "unknown case $case" }
        }
        timed("next reply", chat.turn("Say that again in one short sentence."))
    }

    private suspend fun quality(model: Model) =
        EXCHANGES.forEachIndexed { at, (question, reply) ->
            val title = timed("title ${at + 1}", model.chat(titleRequest(question, reply)))
            log("title ${at + 1} \"${title.text.trim()}\" for \"${question.take(SHOWN)}\"")
        }

    private fun Conversation.turn(text: String): Flow<ChatEvent> =
        send(text) {
            reasoning { enableThinking = false }
            sampling {
                temperature = 0f
                maxTokens = REPLY_TOKENS
            }
        }

    /** The demo's `sdkTitle` and `ChatTitle.prompt`. */
    private fun titleRequest(question: String, reply: String): ChatRequest =
        ChatRequest {
            messages(
                Message.user(
                    "Based on the following interaction, generate a short, concise title (maximum 6-8 words) that " +
                        "captures the main topic. Return ONLY the title text, nothing else. Do not use quotes.\n\n" +
                        "User: $question\n\nAssistant: $reply\n\nTitle:",
                ),
            )
            reasoning { enableThinking = false }
            sampling { maxTokens = TITLE_TOKENS }
        }

    private class Answer(val text: String)

    /** Collects [events], and logs the time to the first text, the whole time, the tokens and how it ended. */
    private suspend fun timed(label: String, events: Flow<ChatEvent>): Answer {
        val start = SystemClock.elapsedRealtime()
        var firstText = -1L
        val text = StringBuilder()
        var done: ChatEvent.Done? = null
        events.collect { event ->
            when (event) {
                is ChatEvent.ContentDelta -> {
                    if (firstText < 0) firstText = SystemClock.elapsedRealtime() - start
                    text.append(event.delta)
                }

                is ChatEvent.Done -> done = event

                else -> Unit
            }
        }
        val t = done?.timings
        log(
            "$label: first text ${firstText}ms, whole ${SystemClock.elapsedRealtime() - start}ms, " +
                "${t?.promptTokens} prompt tokens (${t?.cachedTokens} cached) at ${t?.promptPerSecond} t/s, " +
                "${t?.predictedTokens} written at ${t?.predictedPerSecond} t/s, ${done?.reason}",
        )
        return Answer(text.toString())
    }

    private fun available(): Long {
        val info = ActivityManager.MemoryInfo()
        context.getSystemService(ActivityManager::class.java).getMemoryInfo(info)
        return info.availMem / MIB
    }

    private companion object {
        const val MIB = 1024L * 1024
        const val MEMORY_MILLIS = 100L
        const val DURING_MILLIS = 300L
        const val TITLE_TOKENS = 32 // ChatTitle.MAX_TOKENS
        const val REPLY_TOKENS = 400
        const val SHOWN = 40
        const val SHORT = "What should I pack for a weekend in the mountains?"
        const val PARAGRAPH =
            "The team tested the new pump at low pressure and it ran quietly for nine hours, but a seal near the " +
                "outlet began to leak when the water was cold, so the next test uses a thicker seal and a slower start."
        val NOTES = (1..24).joinToString("\n") { "Day $it: $PARAGRAPH" }

        /** A question and a reply: plain, code, another language, a long first line, small talk, and a list. */
        val EXCHANGES =
            listOf(
                SHORT to "Pack warm layers, a rain jacket, boots, a map, water and some snacks.",
                "Why does this fail? `val x: Int = null`" to
                    "`Int` can't hold null in Kotlin. Use `Int?` if the value may be missing.",
                "¿Cómo se prepara una tortilla de patatas?" to
                    "Fríe las patatas y la cebolla, mézclalas con huevo batido y cuájalo todo en la sartén.",
                "I moved to a new flat last month and the landlord hasn't returned the deposit for the old one, " +
                    "though I left it clean and sent photos. What can I do?" to
                    "Write to them with the photos and a date to answer by, then use the deposit scheme's free help.",
                "hi" to "Hello! What would you like to talk about?",
                "Give me three names for a grey cat" to "1. Ash\n2. Misty\n3. Pebble",
            )
    }
}
