package com.suhel.llamabro

import com.suhel.llamabro.internal.LlamaBroRuntime
import com.suhel.llamabro.internal.RuntimeDispatchers
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.Executors

/** The runtime decides where the SDK's own background work runs : a test replaces it in one place. */
class RuntimeDispatchersTest {
    private val executor = Executors.newSingleThreadExecutor { Thread(it, BACKGROUND) }

    @After
    fun stop() {
        executor.shutdownNow()
    }

    private fun llamaBro(engine: FakeEngine) =
        LlamaBro(
            LlamaBroRuntime(
                engine,
                tempDir(),
                "/b",
                LlamaBroConfig.Default,
                RuntimeDispatchers(background = executor.asCoroutineDispatcher()),
            ),
        )

    @Test
    fun preEncodeRunsOnTheBackgroundDispatcher() =
        runBlocking {
            val engine = FakeEngine()
            val preEncodeThreads = mutableListOf<String>()
            engine.model.onRequest = { r ->
                when {
                    r.endpoint == "chat" && r.body.contains("\"n_predict\":0") ->
                        synchronized(preEncodeThreads) {
                            preEncodeThreads +=
                                threadName()
                        }

                    r.endpoint == "chat" -> {
                        Replies.text("a1").forEach { r.chunk(it) }
                        r.done()
                    }

                    r.endpoint == "slots" -> {
                        r.chunk("""[{"id":0,"is_processing":false}]""")
                        r.done()
                    }

                    else -> {
                        r.chunk("{}")
                        r.done()
                    }
                }
            }
            val model = llamaBro(engine).loadModel(ModelSource.file("/m.gguf"))
            model.conversation { preEncodeAfterReply = true }.send("u1").toList()
            withTimeout(5_000) { while (synchronized(preEncodeThreads) { preEncodeThreads.isEmpty() }) delay(5) }
            assertEquals(listOf(BACKGROUND), synchronized(preEncodeThreads) { preEncodeThreads.toList() })
        }

    @Test
    fun voiceSessionRunsOnTheBackgroundDispatcher() =
        runBlocking {
            val engine = FakeEngine()
            engine.model.infoJson = FakeModel.HEARING_INFO
            engine.model.onRequest = { r ->
                if (r.endpoint == "realtime") r.chunk("""{"type":"session.updated","session":{"id":"s1"}}""")
            }
            val model = llamaBro(engine).loadModel(ModelSource.file("/m.gguf"))
            val session = withTimeout(5_000) { model.voiceSession() }
            val threads =
                synchronized(
                    engine.model.requests,
                ) { engine.model.requestThreads.map { it.name.substringBefore(COROUTINE_SUFFIX) } }
            session.close()
            assertTrue("$threads", threads.isNotEmpty())
            assertEquals(listOf(BACKGROUND), threads.distinct())
        }

    // coroutine debugging appends " @coroutine#n" to the name of the thread a coroutine runs on
    private fun threadName() = Thread.currentThread().name.substringBefore(COROUTINE_SUFFIX)

    private companion object {
        const val BACKGROUND = "lb-test-background"
        const val COROUTINE_SUFFIX = " @coroutine"
    }
}
