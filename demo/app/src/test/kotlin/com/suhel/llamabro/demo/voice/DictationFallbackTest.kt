package com.suhel.llamabro.demo.voice

import com.suhel.llamabro.MediaSource
import com.suhel.llamabro.Model
import com.suhel.llamabro.ModelSource
import com.suhel.llamabro.audio.TranscriptionSession
import com.suhel.llamabro.demo.audio.SampleSource
import com.suhel.llamabro.testing.FakeLlamaBro
import com.suhel.llamabro.transcribe
import com.suhel.llamabro.transcriptionSession
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import kotlin.concurrent.thread

/** A dictation whose realtime session goes away: what it hadn't written down is written by the next way. */
class DictationFallbackTest {
    @get:Rule val folder = TemporaryFolder()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    @After fun end() = scope.cancel()

    /** Says [before], waits for [gate], then says [after]. */
    private class Mic(private val before: List<Short>, after: List<Short>) : SampleSource {
        val gate = CountDownLatch(1)
        private val all = before + after
        private var next = 0
        override val rate = RATE

        override fun read(buffer: ShortArray): Int {
            if (next == before.size) gate.await()
            if (next == all.size) return -1
            Thread.sleep(PACE_MILLIS)
            val level = all[next++]
            for (i in buffer.indices) buffer[i] = if (i % 2 == 0) level else (-level).toShort()
            return buffer.size
        }

        override fun close() = Unit
    }

    private fun blocks(vararg runs: Pair<Short, Int>): List<Short> = runs.flatMap { (level, n) -> List(n) { level } }

    private suspend fun model(fake: FakeLlamaBro): Model =
        fake.llamaBro.loadModel(ModelSource.file("/models/omni.gguf"))

    /** The seconds of sound in each piece sent to be transcribed, not counting the last pass, which fails. */
    private val pieces = CopyOnWriteArrayList<Int>()

    private fun dictation(
        model: Model,
        mic: Mic,
        noPasses: Model,
        openSession: suspend (Int) -> TranscriptionSession = { rate ->
            model.transcriptionSession { inputSampleRate = rate }
        },
    ): Dictation =
        Dictation(
            model,
            { mic },
            File(folder.root, "dictation.wav"),
            scope,
            finishMillis = FINISH_MILLIS,
            openSession = openSession,
            transcribeClip = { source ->
                if (source is MediaSource.Bytes) {
                    pieces += (source.bytes.size - WAV_HEADER) / (Short.SIZE_BYTES * BLOCK)
                    "piece ${pieces.size}"
                } else {
                    noPasses.transcribe(source).text
                }
            },
        )

    private val first = blocks(LOUD to 20, QUIET to 2)
    private val rest = blocks(LOUD to 20, QUIET to 29)

    /** Dictates [first], lets [lose] take the session away, says the [rest] and finishes. */
    private fun dictating(live: Boolean, lose: suspend (FakeLlamaBro, Model) -> Unit): DictationResult =
        runBlocking {
            val fake =
                FakeLlamaBro {
                    supportsAudio = true
                    streamsAudio = true
                    transcribesLive = live
                }
            val noPasses = FakeLlamaBro { supportsAudio = true }
            val model = model(fake)
            val mic = Mic(first, rest)
            val dictation = dictation(model, mic, model(noPasses))
            dictation.start()
            withTimeout(
                TIMEOUT,
            ) { dictation.state.first { it.route != null && it.millis >= first.size * BLOCK_MILLIS } }
            lose(fake, model)
            withTimeout(TIMEOUT) { dictation.state.first { it.route == DictationRoute.Pieces } }
            mic.gate.countDown()
            withTimeout(TIMEOUT) { dictation.state.first { it.text.isNotEmpty() } }
            withTimeout(TIMEOUT) { dictation.finish() }
        }

    @Test fun whatAFailedSessionHadntWrittenIsInTheNextPiece() {
        val result = dictating(live = false) { _, model -> model.closeAndJoin() }
        assertEquals(DictationResult.Heard("piece 1"), result)
        // all of it: the recording's last pass failed, so the piece is the only place it is
        assertTrue("$pieces blocks", pieces.single() >= first.size + SPOKEN_REST)
    }

    @Test fun aSessionTheServerEndsGoesOnInPiecesToo() {
        val result = dictating(live = false) { fake, _ -> fake.endRealtimeSessions() }
        assertEquals(DictationResult.Heard("piece 1"), result)
        assertTrue("$pieces blocks", pieces.single() >= first.size + SPOKEN_REST)
    }

    @Test fun whatWasSaidWhileTheSessionWasRefusedIsInTheFirstPiece() =
        runBlocking {
            val noSession = FakeLlamaBro { supportsAudio = true }
            val model = model(noSession)
            val refuse = CountDownLatch(1)
            val mic = Mic(first, rest)
            val dictation =
                dictation(model, mic, model(FakeLlamaBro { supportsAudio = true })) { rate ->
                    // the refusal comes once the first words are in
                    withContext(Dispatchers.IO) { refuse.await() }
                    model.transcriptionSession { inputSampleRate = rate }
                }
            dictation.start()
            withTimeout(TIMEOUT) { dictation.state.first { it.millis >= first.size * BLOCK_MILLIS } }
            refuse.countDown()
            withTimeout(TIMEOUT) { dictation.state.first { it.route == DictationRoute.Pieces } }
            mic.gate.countDown()
            withTimeout(TIMEOUT) { dictation.state.first { it.text.isNotEmpty() } }
            assertEquals(DictationResult.Heard("piece 1"), withTimeout(TIMEOUT) { dictation.finish() })
            assertTrue("$pieces blocks", pieces.single() >= first.size + SPOKEN_REST)
        }

    /**
     * The server ends the session as the dictation sends its last commit, before or after answering it: a session
     * ending while the dictation finishes is no failure to go on from, so nothing goes on in pieces. The answer is the
     * session's text, or, when the end came first, a failed transcription (never an empty one).
     */
    @Test fun aSessionEndedAsTheDictationFinishesIsNoFailure() {
        for (live in listOf(true, false)) {
            repeat(RACE_ROUNDS) { round ->
                runBlocking {
                    pieces.clear()
                    val fake =
                        FakeLlamaBro {
                            supportsAudio = true
                            streamsAudio = true
                            transcribesLive = live
                        }
                    fake.transcription("all of it")
                    val model = model(fake)
                    val mic = Mic(first, emptyList()).apply { gate.countDown() }
                    val dictation = dictation(model, mic, model(FakeLlamaBro { supportsAudio = true }))
                    val routes = CopyOnWriteArrayList<DictationRoute?>()
                    val watching = scope.launch { dictation.state.collect { routes += it.route } }
                    // the server goes away as soon as the last commit reaches it, while or before it answers
                    val server =
                        thread {
                            while (fake.realtimeEvents.none { it.contains("\"final\":true") }) Thread.onSpinWait()
                            fake.endRealtimeSessions()
                        }
                    dictation.start()
                    withTimeout(TIMEOUT) { dictation.state.first { it.millis >= first.size * BLOCK_MILLIS } }
                    val asked = System.nanoTime()
                    val result = withTimeout(TIMEOUT) { dictation.finish() }
                    val tookMillis = (System.nanoTime() - asked) / 1_000_000
                    server.join(TIMEOUT)
                    watching.cancel()
                    val where = "live $live, round $round"
                    val answers = listOf(DictationResult.Heard("all of it"), DictationResult.TranscriptionFailed)
                    assertTrue("$where: $result", result in answers)
                    assertTrue("$where: $routes", DictationRoute.Pieces !in routes)
                    assertTrue("$where: $pieces", pieces.isEmpty())
                    // an answer that will never come isn't waited for
                    assertTrue("$where: took $tookMillis ms", tookMillis < FINISH_MILLIS)
                }
            }
        }
    }

    private companion object {
        const val RATE = 16_000
        const val LOUD: Short = 8_000
        const val QUIET: Short = 0
        const val BLOCK_MILLIS = 50
        const val BLOCK = RATE * BLOCK_MILLIS / 1_000
        const val WAV_HEADER = 44
        const val SPOKEN_REST = 20
        const val PACE_MILLIS = 3L
        const val FINISH_MILLIS = 2_000L
        const val TIMEOUT = 10_000L
        const val RACE_ROUNDS = 40
    }
}
