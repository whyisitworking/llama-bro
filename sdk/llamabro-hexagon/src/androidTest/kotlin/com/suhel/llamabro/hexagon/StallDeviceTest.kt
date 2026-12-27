package com.suhel.llamabro.hexagon

import android.system.Os
import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.suhel.llamabro.DeviceKind
import com.suhel.llamabro.DevicePolicy
import com.suhel.llamabro.Endpoint
import com.suhel.llamabro.LlamaBro
import com.suhel.llamabro.LlamaBroException
import com.suhel.llamabro.Model
import com.suhel.llamabro.ModelSource
import com.suhel.llamabro.Speculative
import com.suhel.llamabro.devicetest.StrictGuardRule
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.single
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/**
 * An NPU that stops answering (F250, F251, D296), in an app's own process: the backend's test switch
 * keeps one response from the host, and the rest is what a real stall runs: the 10 s limit, the kill of the NPU's
 * process and the new session.
 */
@RunWith(AndroidJUnit4::class)
class StallDeviceTest {
    @get:Rule(order = Int.MIN_VALUE)
    val strict = StrictGuardRule()

    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val llama = LlamaBro.create(context)
    private val model = file("Qwen3.5-4B-Q4_K_M.gguf")

    private fun file(name: String) = File(context.getExternalFilesDir(null), name).path

    @After
    fun noStallIsLeftForTheNextTest() = Os.setenv(TEST_STALL, "0", true)

    private fun stallNext() = Os.setenv(TEST_STALL, "1", true)

    private suspend fun load(): Model =
        llama.loadModel(ModelSource.file(model)) { devicePolicy = DevicePolicy.Only(DeviceKind.Npu) }

    private suspend fun loadWithDraft(): Model =
        llama.loadModel(ModelSource.file(model) { draft = file("Qwen3.5-4B-DFlash-Q8_0.gguf") }) {
            devicePolicy = DevicePolicy.Only(DeviceKind.Npu)
            speculative = Speculative.DFlash()
            ramCacheMib = 0 // as DflashDeviceTest: room for the draft
        }

    private fun body(tokens: Int, stream: Boolean) =
        """{"prompt":"Write a short story about a lighthouse keeper.","n_predict":$tokens,"temperature":0,""" +
            """"ignore_eos":true,"stream":$stream}"""

    private suspend fun Model.story(): String =
        (Json.parseToJsonElement(rawRequest(Endpoint.Completion, body(TOKENS, stream = false)).single()) as JsonObject)
            .getValue("content")
            .jsonPrimitive.content

    /** Starts a long reply, stalls the NPU in the middle of it, and gives what the caller got. */
    private suspend fun Model.stalledStory(): LlamaBroException.DeviceStalled {
        var chunks = 0
        try {
            rawRequest(Endpoint.Completion, body(LONG, stream = true))
                .onEach { if (++chunks == STALL_AT) stallNext() }
                .collect()
        } catch (e: LlamaBroException.DeviceStalled) {
            assertTrue("$chunks chunks", chunks >= STALL_AT)
            return e
        }
        fail("the reply ended without the stall, after $chunks chunks")
        error("unreachable")
    }

    @Test
    fun aStalledReplyFailsAndTheLoadedModelAnswersAsBefore() =
        runBlocking {
            load().use { model ->
                val before = model.story()
                val files = openFiles()
                repeat(RESETS) { reset ->
                    val stalled = model.stalledStory()
                    assertEquals("HTP0 stopped answering and was reset", stalled.message)
                    assertEquals("after reset ${reset + 1}", before, model.story())
                }
                Log.i("Stall", "$RESETS resets: open files $files -> ${openFiles()}")
            }
            // the NPU's session outlives the model: a model loaded into the new one answers too
            load().use { assertTrue(it.story().isNotBlank()) }
        }

    /** A draft's passes also wait on events, whose fences the reset must keep and settle. */
    @Test
    fun aStalledReplyWithADraftModelFailsAndTheNextOneIsRight() =
        runBlocking {
            val stalledMiB =
                loadWithDraft().use { model ->
                    assertTrue("${model.loadReport}", model.loadReport.speculative is Speculative.DFlash)
                    val before = model.story()
                    repeat(RESETS) { reset ->
                        assertEquals("HTP0 stopped answering and was reset", model.stalledStory().message)
                        assertEquals("after reset ${reset + 1}", before, model.story())
                    }
                    // closed with the session still lost: nothing may wait for what the kill dropped
                    model.stalledStory()
                    checkNotNull(memAvailableMiB())
                }
            // the driver would keep a stalled model's memory until a new session opens
            val freedMiB = checkNotNull(settleMemory()) - stalledMiB
            Log.i("Stall", "closed while stalled: $freedMiB MiB came back")
            assertTrue("only $freedMiB MiB came back", freedMiB >= File(model).length() / MIB)
            load().use { assertTrue(it.story().isNotBlank()) }
        }

    @Test
    fun aStallWhileLoadingFailsTheLoadAndTheNextOneWorks() =
        runBlocking {
            stallNext()
            try {
                load().close()
                fail("the load didn't notice the stall")
            } catch (e: LlamaBroException.DeviceUnavailable) {
                assertTrue("$e", "stopped answering" in e.message.orEmpty())
            }
            load().use { assertTrue(it.story().isNotBlank()) }
        }

    private fun openFiles(): Int = File("/proc/self/fd").list().orEmpty().size

    private companion object {
        const val TOKENS = 32
        const val STALL_AT = 8
        const val LONG = 256
        const val RESETS = 3
        const val MIB = 1L shl 20
    }
}
