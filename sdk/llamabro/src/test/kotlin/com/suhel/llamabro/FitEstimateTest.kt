package com.suhel.llamabro

import com.suhel.llamabro.internal.LlamaBroRuntime
import com.suhel.llamabro.internal.MemoryBudget
import com.suhel.llamabro.internal.RuntimeDispatchers
import com.suhel.llamabro.spi.Engine
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.TestCoroutineScheduler
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.util.concurrent.atomic.AtomicInteger
import kotlin.time.Duration.Companion.seconds

@OptIn(ExperimentalCoroutinesApi::class)
class FitEstimateTest {
    @Test fun estimateFitUsesFirstLoadableDeviceAndSameBudget() =
        runBlocking {
            val fake =
                FakeEngine().apply {
                    backendsJson = """[{"name":"cpu","loaded":true,"error":null,"devices":["CPU"]},
                {"name":"opencl","loaded":true,"error":null,"devices":["GPUOpenCL"]},
                {"name":"hexagon","loaded":true,"error":null,"devices":["HTP0"]}]"""
                }
            var sent: String? = null
            val engine =
                object : Engine by fake {
                    override fun fitEstimate(configJson: String): String {
                        sent = configJson
                        return """{"fits":true,"n_ctx":8192,"n_ctx_min":4096,"used_min_mib":3805,
                    "used_max_mib":4300,"budget_mib":5632}"""
                    }
                }
            val gib = 1024L * 1024 * 1024
            val llama =
                LlamaBro(
                    LlamaBroRuntime(
                        engine,
                        tempDir(),
                        null,
                        LlamaBroConfig.Default,
                        memorySnapshot = { MemoryBudget.Snapshot(8 * gib, gib) },
                    ),
                )
            val source = ModelSource.file("/model.gguf") { draft = "/draft.gguf" }
            val estimate =
                llama.estimateFit(source) {
                    devicePolicy = DevicePolicy.Prefer(DeviceKind.Gpu)
                    speculative = Speculative.DFlash()
                }
            assertEquals(DeviceKind.Npu, estimate.device)
            assertEquals("HTP0", estimate.deviceName)
            assertEquals(true, estimate.fits)
            assertEquals(8192, estimate.contextTokens)
            assertEquals(4096, estimate.minContextTokens)
            assertEquals(3805L * 1024 * 1024, estimate.bytesAtMinimum)
            assertEquals(4300L * 1024 * 1024, estimate.bytesAtCeiling)
            assertEquals(5632L * 1024 * 1024, estimate.budgetBytes)
            val config = Json.parseToJsonElement(requireNotNull(sent)).jsonObject
            assertEquals(listOf("HTP0"), config.getValue("devices").jsonArray.map { it.jsonPrimitive.content })
            assertEquals("5632", config.getValue("memory_budget_mib").jsonPrimitive.content)
            assertEquals("/draft.gguf", config.getValue("draft_path").jsonPrimitive.content)
            assertTrue(fake.loadConfigs.isEmpty())
        }

    private val gib = 1024L * 1024 * 1024

    /**
     * A runtime on virtual time: its clock, its pauses and its IO dispatcher are the test's scheduler, so a wait of
     * seconds takes none. [available] is what the n-th read of Android's memory says (n from 0, counted from [reset]).
     */
    private class Rig(scheduler: TestCoroutineScheduler, available: (Int) -> Long) {
        val reads = AtomicInteger()
        var sent: String? = null
        private val fake = FakeEngine()
        private val engine =
            object : Engine by fake {
                override fun fitEstimate(configJson: String): String {
                    sent = configJson
                    return """{"fits":true,"n_ctx":8192,"n_ctx_min":4096,"used_min_mib":100,"used_max_mib":200,
                    "budget_mib":1}"""
                }
            }
        val llama =
            LlamaBro(
                LlamaBroRuntime(
                    engine,
                    tempDir(),
                    null,
                    LlamaBroConfig.Default,
                    RuntimeDispatchers(io = UnconfinedTestDispatcher(scheduler)),
                    memorySnapshot = { MemoryBudget.Snapshot(available(reads.getAndIncrement()), 1024L * 1024 * 1024) },
                    // not 0 at the start: 0 means "nothing has closed yet"
                    nanoTime = { START + scheduler.currentTime * NANOS_PER_MILLI },
                ),
            )

        suspend fun close() = llama.loadModel(ModelSource.file("/m.gguf")).closeAndJoin()

        /** The budget (MiB) an estimate sent to the engine. */
        suspend fun estimate(): Long {
            reads.set(0)
            llama.estimateFit(ModelSource.file("/m.gguf"))
            val config = Json.parseToJsonElement(requireNotNull(sent)).jsonObject
            return config
                .getValue("memory_budget_mib")
                .jsonPrimitive.content
                .toLong()
        }

        companion object {
            const val START = 1_000_000_000L
            const val NANOS_PER_MILLI = 1_000_000L
        }
    }

    // memory that comes back late, as an NPU's does about a second after a native close (F124): 2, 3, then 4 GiB
    private val risingThenSettled = { n: Int -> longArrayOf(2 * gib, 3 * gib, 4 * gib)[minOf(n, 2)] }

    @Test fun anEstimateRightAfterACloseWaitsForTheMemoryToComeBack() =
        runTest(timeout = 10.seconds) {
            val settled = Rig(testScheduler) { 4 * gib }.estimate()
            val rig = Rig(testScheduler, risingThenSettled)
            rig.close()
            val before = testScheduler.currentTime
            // the budget an estimate reads is the settled one, the same a load would read, not the first low reading
            assertEquals(settled, rig.estimate())
            val waited = testScheduler.currentTime - before
            assertTrue("it waited $waited ms of virtual time for the memory", waited in 200..2_000)
        }

    @Test fun anEstimateOutsideTheWindowAfterACloseDoesNotWait() =
        runTest(timeout = 10.seconds) {
            val rig = Rig(testScheduler, risingThenSettled)
            rig.close()
            delay(3_001)
            val before = testScheduler.currentTime
            val budget = rig.estimate()
            assertEquals("no time passed", before, testScheduler.currentTime)
            assertEquals("and the first reading is the one used", Rig(testScheduler) { 2 * gib }.estimate(), budget)
        }

    @Test fun anEstimateWhenNothingHasClosedDoesNotWait() =
        runTest(timeout = 10.seconds) {
            val rig = Rig(testScheduler, risingThenSettled)
            val before = testScheduler.currentTime
            rig.estimate()
            assertEquals(before, testScheduler.currentTime)
        }

    @Test fun theWaitIsLimitedToTwoSecondsWhenTheMemoryKeepsRising() =
        runTest(timeout = 10.seconds) {
            val rig = Rig(testScheduler) { n -> (n + 2) * gib }
            rig.close()
            val before = testScheduler.currentTime
            rig.estimate()
            val waited = testScheduler.currentTime - before
            assertTrue("it waited $waited ms, no more than the limit and its last step", waited in 2_000..2_100)
        }

    @Test fun aCancelledEstimateStopsWaitingAndReadsNoMore() =
        runTest(timeout = 10.seconds) {
            val rig = Rig(testScheduler) { n -> (n + 2) * gib }
            rig.close()
            rig.reads.set(0)
            val estimating = launch { rig.llama.estimateFit(ModelSource.file("/m.gguf")) }
            testScheduler.runCurrent()
            delay(250)
            val readsWhenCancelled = rig.reads.get()
            estimating.cancelAndJoin()
            delay(5_000)
            assertTrue("it was waiting, reading as it went", readsWhenCancelled >= 2)
            assertEquals("and read no more once cancelled", readsWhenCancelled, rig.reads.get())
        }

    @Test fun fakeEngineEstimateHasNullFits() =
        runBlocking {
            val estimate = testLlamaBro().estimateFit(ModelSource.file("/model.gguf"))
            assertNull(estimate.fits)
            assertNull(estimate.contextTokens)
            assertNull(estimate.budgetBytes)
            assertEquals(0L, estimate.bytesAtMinimum)
        }

    @Test fun dflashWithoutDraftFailsBeforeNativeInit() {
        val fake = FakeEngine()
        try {
            runBlocking {
                testLlamaBro(fake).estimateFit(ModelSource.file("/model.gguf")) {
                    speculative = Speculative.DFlash()
                }
            }
            fail("DFlash needs a draft")
        } catch (error: IllegalArgumentException) {
            assertTrue(error.message!!.contains("draft ="))
        }
        assertTrue(fake.initConfigs.isEmpty())
    }

    private val cpu = """{"name":"cpu","loaded":true,"error":null,"devices":["CPU"]}"""
    private val opencl = """{"name":"opencl","loaded":true,"error":null,"devices":["GPUOpenCL"]}"""

    @Test fun estimateSkipsTheGpuWhenDraftingAndNamesWhy() {
        for (spec in listOf(Speculative.Mtp(4), Speculative.Ngram(), Speculative.Ngram(then = Speculative.Mtp(4)))) {
            val fake = FakeEngine().apply { backendsJson = "[$cpu,$opencl]" }
            val estimate =
                runBlocking { testLlamaBro(fake).estimateFit(ModelSource.file("/m.gguf")) { speculative = spec } }
            assertEquals(spec.toString(), DeviceKind.Cpu, estimate.device)
            val plain = runBlocking { testLlamaBro(fake).estimateFit(ModelSource.file("/m.gguf")) }
            assertEquals(DeviceKind.Gpu, plain.device)
            try {
                runBlocking {
                    testLlamaBro(fake).estimateFit(ModelSource.file("/m.gguf")) {
                        speculative = spec
                        devicePolicy = DevicePolicy.Only(DeviceKind.Gpu)
                    }
                }
                fail("Only(Gpu) with $spec estimated")
            } catch (x: LlamaBroException.DeviceUnavailable) {
                assertEquals(DeviceKind.Gpu, x.kind)
                assertTrue(x.message, x.message!!.startsWith("no Gpu device could estimate the model: "))
                assertTrue(x.message, x.message!!.contains("OpenCL"))
            }
        }
    }

    private val hexagon = """{"name":"hexagon","loaded":true,"error":null,"devices":["HTP0"]}"""

    @Test fun estimateWithMtpGoesToTheNpuWhenThereIsOne() {
        val fake = FakeEngine().apply { backendsJson = "[$cpu,$opencl,$hexagon]" }
        val estimate =
            runBlocking {
                testLlamaBro(fake).estimateFit(ModelSource.file("/m.gguf")) { speculative = Speculative.Mtp(4) }
            }
        assertEquals(DeviceKind.Npu, estimate.device)
    }

    @Test fun estimateWithDFlashSkipsTheGpu() {
        val fake = FakeEngine().apply { backendsJson = "[$cpu,$opencl]" }
        val source = ModelSource.file("/m.gguf") { draft = "/d.gguf" }
        val estimate = runBlocking { testLlamaBro(fake).estimateFit(source) { speculative = Speculative.DFlash() } }
        assertEquals(DeviceKind.Cpu, estimate.device)
    }
}
