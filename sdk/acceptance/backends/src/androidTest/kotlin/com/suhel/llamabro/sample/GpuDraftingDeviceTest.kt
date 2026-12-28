package com.suhel.llamabro.sample

import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.suhel.llamabro.DeviceKind
import com.suhel.llamabro.DevicePolicy
import com.suhel.llamabro.LlamaBro
import com.suhel.llamabro.ModelSource
import com.suhel.llamabro.Speculative
import com.suhel.llamabro.chat
import com.suhel.llamabro.chat.ChatEvent
import com.suhel.llamabro.chat.ChatRequest
import com.suhel.llamabro.chat.Message
import com.suhel.llamabro.devicetest.StrictGuardRule
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/**
 * D299: an app's choice to draft runs on the GPU. Until llama.cpp b13729 the first drafted batch aborted ggml-opencl and
 * the process with it (F80, F253), so a regression here ends the test run, not only the test. Speeds are logged, not
 * asserted.
 */
@RunWith(AndroidJUnit4::class)
class GpuDraftingDeviceTest {
    @get:Rule(order = Int.MIN_VALUE)
    val strict = StrictGuardRule()

    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val llama = LlamaBro.create(context)
    private val path = File(context.filesDir, "Qwen3.5-4B-Q4_K_M.gguf").path

    private fun copyWith(drafting: Speculative) =
        runBlocking {
            val model =
                llama.loadModel(ModelSource.file(path)) {
                    devicePolicy = DevicePolicy.Only(DeviceKind.Gpu)
                    speculative = drafting
                }
            try {
                assertEquals(model.loadReport.toString(), drafting, model.loadReport.speculative)
                val lines = (1..LINES).joinToString("\n") { "Line $it: the build copies libllama.so into jniLibs." }
                val events =
                    model
                        .chat(
                            ChatRequest {
                                messages(Message.user("Repeat this text exactly, and nothing else:\n\n$lines"))
                                sampling {
                                    temperature = 0f
                                    maxTokens = REPLY_TOKENS
                                }
                                reasoning { enableThinking = false }
                            },
                        ).toList()
                val timings = checkNotNull(events.filterIsInstance<ChatEvent.Done>().single().timings)
                val text = events.filterIsInstance<ChatEvent.ContentDelta>().joinToString("") { it.delta }
                Log.i(
                    "GpuDrafting",
                    "$drafting: ${timings.draftAccepted} of ${timings.draftTokens} accepted, " +
                        "${timings.predictedPerSecond} t/s",
                )
                assertTrue("$timings", (timings.draftAccepted ?: 0) > 0)
                assertTrue(text, text.trim().startsWith("Line 1: the build copies libllama.so"))
            } finally {
                model.closeAndJoin()
            }
        }

    @Test fun mtpDraftsOnTheGpu() {
        assumeTrue("full flavor only", BuildConfig.FULL_SUITE)
        copyWith(Speculative.Mtp(4))
    }

    @Test fun ngramDraftsOnTheGpu() {
        assumeTrue("full flavor only", BuildConfig.FULL_SUITE)
        copyWith(Speculative.Ngram())
    }

    private companion object {
        const val LINES = 12
        const val REPLY_TOKENS = 160
    }
}
