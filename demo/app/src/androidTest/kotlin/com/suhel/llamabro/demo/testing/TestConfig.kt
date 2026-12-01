package com.suhel.llamabro.demo.testing

import com.suhel.llamabro.LlamaBro
import com.suhel.llamabro.demo.audio.SampleSource
import com.suhel.llamabro.demo.audio.SessionFocus
import com.suhel.llamabro.demo.audio.SpeechOutput
import com.suhel.llamabro.demo.chat.ChatLibrary
import com.suhel.llamabro.demo.chat.Streamer
import com.suhel.llamabro.demo.chat.TitleAsker
import com.suhel.llamabro.demo.models.DownloadScheduler
import com.suhel.llamabro.demo.models.ModelDiscovery
import com.suhel.llamabro.hub.LlamaBroHub
import java.util.UUID
import java.util.concurrent.ConcurrentLinkedQueue

/**
 * What a test changes about the app's container. Every config names its own database, DataStore, token and image
 * files, so tests never see each other's data. Later tasks add the engine, the hub endpoint and the scheduler.
 */
data class TestConfig(
    val databaseName: String,
    val settingsName: String,
    val tokenFileName: String,
    val imagesDirName: String,
    val clock: () -> Long,
    /** A fake engine and hub (`FakeLlamaBroHub`'s) for screens that need no model; null uses the real ones. */
    val llamaBro: LlamaBro? = null,
    val hub: LlamaBroHub? = null,
    val streamer: Streamer? = null,
    /** Records downloads instead of starting WorkManager's; null uses the real one. */
    val scheduler: DownloadScheduler? = null,
    /** Search and a repo's files over the fake hub, with sizes it can't hold; null uses the app's own. */
    val discovery: ModelDiscovery? = null,
    /** Tests never meet the system's notification dialog, except the journeys about that dialog. */
    val asksForNotifications: Boolean = false,
    /** Tests never record the room: a voice message's samples come from a script (D76). */
    val microphone: () -> SampleSource = { ScriptedVoice() },
    /** Voice mode's microphone (D100, D191): a quiet room with turns the test says ([ScriptedRoom]). */
    val voiceMicrophone: (SessionFocus) -> SampleSource = { ScriptedVoice() },
    /** Voice mode plays nothing in tests: the reply's speech is counted, not heard. */
    val speech: (rate: Int) -> SpeechOutput = { SilentSpeech() },
    /** The library a chat answers from, over passages the test chooses; null uses the app's own. */
    val chatLibrary: ChatLibrary? = null,
    /** Titles chats (D220); null by default: the fake's scripted replies are the chat's. */
    val askTitle: TitleAsker? = null,
) {
    companion object {
        fun fresh(
            clock: () -> Long = System::currentTimeMillis,
            llamaBro: LlamaBro? = null,
            hub: LlamaBroHub? = null,
            streamer: Streamer? = null,
            scheduler: DownloadScheduler? = null,
            discovery: ModelDiscovery? = null,
            asksForNotifications: Boolean = false,
            chatLibrary: ChatLibrary? = null,
        ): TestConfig {
            val id = UUID.randomUUID().toString().take(8)
            return TestConfig(
                "chats-$id.db",
                "settings-$id",
                "hf_token-$id.bin",
                "images-$id",
                clock,
                llamaBro,
                hub,
                streamer,
                scheduler,
                discovery,
                asksForNotifications,
                chatLibrary = chatLibrary,
            )
        }
    }
}

/**
 * Voice mode's room in the phone tests (D191): quiet, paced like a microphone (50 ms a block, so two minutes of quiet
 * take two minutes), with turns queued by the test. What is said while no microphone is open is not heard later.
 */
class ScriptedRoom {
    private val queue = ConcurrentLinkedQueue<Short>()

    /** Queues a turn: a short quiet, [blocks] of speech, and the pause that ends it. */
    fun say(blocks: Int = 20) {
        repeat(QUIET_BEFORE) { queue.add(QUIET) }
        repeat(blocks) { queue.add(SPEECH) }
        repeat(PAUSE_BLOCKS) { queue.add(QUIET) }
    }

    /** A microphone on the room: it reads what was queued, then quiet; -1 once it is closed. */
    fun open(): SampleSource {
        queue.clear()
        return object : SampleSource {
            override val rate = 16_000

            @Volatile private var closed = false

            override fun read(buffer: ShortArray): Int {
                if (closed) return -1
                Thread.sleep(BLOCK_MILLIS)
                buffer.fill(queue.poll() ?: QUIET)
                return buffer.size
            }

            override fun close() {
                closed = true
            }
        }
    }

    private companion object {
        const val BLOCK_MILLIS = 50L
        const val QUIET_BEFORE = 6
        const val PAUSE_BLOCKS = 20
        const val QUIET: Short = 100
        const val SPEECH: Short = 8_000
    }
}

/**
 * Voice mode's speaker in the phone tests (D191): plays nothing, but takes as long as the speech would, so a journey can
 * catch the reply Speaking and stop it. A stop ends the write under way.
 */
class PacedSpeech(private val rate: Int) : SpeechOutput {
    @Volatile private var stops = 0

    override val level: Float = 0.5f

    override fun write(pcm: ShortArray) {
        val mark = stops
        var left = pcm.size * MILLIS_PER_SECOND / rate
        while (left > 0 && stops == mark) {
            Thread.sleep(minOf(left, SLICE_MILLIS))
            left -= SLICE_MILLIS
        }
    }

    override suspend fun drain() = Unit

    override fun stop() {
        stops++
    }

    override fun close() = Unit

    private companion object {
        const val MILLIS_PER_SECOND = 1_000L
        const val SLICE_MILLIS = 20L
    }
}

/** Plays nothing, at once: the speaker in the phone tests (D100). */
class SilentSpeech : SpeechOutput {
    override fun write(pcm: ShortArray) = Unit

    override val level: Float = 0f

    override suspend fun drain() = Unit

    override fun stop() = Unit

    override fun close() = Unit
}

/**
 * In reads of 50 ms: a quiet moment, which tells the voice from the room's steady sound (D192), a voice for [blocks]
 * and the quiet [after] it; then the end, as a microphone taken by a call ends (D76).
 */
class ScriptedVoice(private val blocks: Int = 20, private val after: Int = 0) : SampleSource {
    private var reads = 0
    override val rate = 16_000

    override fun read(buffer: ShortArray): Int {
        val read = reads++
        if (read >= QUIET_BEFORE + blocks + after) return -1
        val voice = read in QUIET_BEFORE until QUIET_BEFORE + blocks
        buffer.indices.forEach {
            buffer[it] =
                if (!voice) {
                    0
                } else if (it % 2 == 0) {
                    4_000
                } else {
                    -4_000
                }
        }
        return buffer.size
    }

    override fun close() = Unit

    private companion object {
        const val QUIET_BEFORE = 4
    }
}
