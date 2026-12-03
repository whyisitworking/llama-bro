package com.suhel.llamabro.demo.voice

import com.suhel.llamabro.LlamaBroException
import com.suhel.llamabro.MediaSource
import com.suhel.llamabro.Model
import com.suhel.llamabro.audio.TranscriptionEvent
import com.suhel.llamabro.audio.TranscriptionSession
import com.suhel.llamabro.demo.audio.DictationEnd
import com.suhel.llamabro.demo.audio.Levels
import com.suhel.llamabro.demo.audio.PauseDetector
import com.suhel.llamabro.demo.audio.RecordingFailure
import com.suhel.llamabro.demo.audio.SampleSource
import com.suhel.llamabro.demo.audio.VoiceRecorder
import com.suhel.llamabro.demo.audio.Wav
import com.suhel.llamabro.demo.audio.WavWriter
import com.suhel.llamabro.demo.audio.blocks
import com.suhel.llamabro.demo.data.MILLIS_PER_SECOND
import com.suhel.llamabro.transcribe
import com.suhel.llamabro.transcriptionSession
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.DelicateCoroutinesApi
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.transformWhile
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException

/** How dictation turns speech into text, once it knows (D140). */
enum class DictationRoute {
    /** Upstream's live transcription: text streams while the person speaks (LFM3). */
    Live,

    /** A realtime session transcribing per commit: a piece at each pause. */
    PerPause,

    /** No realtime session for this model (Qwen3-ASR): each piece goes to `transcribe`. */
    Pieces,
}

/** What the message bar shows while dictating: the text so far, the live levels, the time, and the stage. */
data class DictationState(
    val text: String = "",
    /** The newest levels, at most as many as the strip draws. */
    val levels: List<Float> = emptyList(),
    val millis: Long = 0,
    /** Still listening; false once stopped, while the last text comes in. */
    val listening: Boolean = true,
    /** Known once the realtime session answered or was refused. */
    val route: DictationRoute? = null,
)

/** How a dictation came to stop listening by itself (D193). */
enum class ListeningEnd {
    /** At a pause, at the length limit, or because the microphone was taken: what was heard is to be written down. */
    WriteDown,

    /** Nothing was said for [DictationEnd.IDLE_MS]: there is nothing to write down. */
    NothingSaid,
}

/** How a dictation ended. */
sealed interface DictationResult {
    /** The words heard; empty when nothing was said. */
    data class Heard(val text: String) : DictationResult

    /** Speech was recorded, but the model couldn't write any of it down: its transcription failed. */
    data object TranscriptionFailed : DictationResult

    /** The microphone or the recording failed; `start`'s `onFailure` said which. */
    data object RecordingFailed : DictationResult

    /** `cancel` threw the dictation away before it finished: there is nothing to say. */
    data object Discarded : DictationResult
}

/**
 * Speech to text into the message bar (D140), as llama.cpp's web client dictates (b12653 ui/lib/voice/src/session.ts):
 * the microphone's audio goes to a realtime transcription session when the model has one, and the text streams in (or
 * comes a piece at each pause); a model without one, or whose session fails, gets each piece transcribed over
 * `transcribe`. When the person stops, a recording cut into pieces is transcribed once more as a whole, punctuated by
 * meaning rather than by the pauses, and that text replaces the pieces'. The recording is kept in [clip] while it runs
 * and deleted at the end. A recording stops at [limitMillis], which is also upstream's longest whole pass (2 minutes),
 * and, unlike upstream's, at a pause after speech or when nothing is said ([DictationEnd], D193).
 *
 * An actor ([Steps]): [start], [finish] and [cancel] are steps on its one thread, and everything below is touched only
 * there. The microphone is read and the recording written on [io], by a reader that owns both and hands each block over
 * through a channel; it closes the channel at its end, with the reason when the recording failed. The actor tells it to
 * stop through a state flow, the one thing both sides touch.
 *
 * The transcription's `prompt` is left unset: upstream puts it in place of the model's own instruction (D138).
 */
class Dictation(
    private val model: Model,
    private val open: () -> SampleSource,
    private val clip: File,
    private val scope: CoroutineScope,
    private val language: String? = null,
    private val limitMillis: Long = VoiceRecorder.LIMIT_MILLIS,
    /** How long the last piece may take to come back before the text so far stands. */
    private val finishMillis: Long = FINISH_MILLIS,
    private val io: CoroutineDispatcher = Dispatchers.IO,
    dispatcher: CoroutineDispatcher = Dispatchers.Default,
    /** Opens [model]'s realtime transcription session for audio at a rate; tests pass their own to hold it open. */
    private val openSession: suspend (rate: Int) -> TranscriptionSession = { rate ->
        val spoken = language
        model.transcriptionSession {
            this.language = spoken
            inputSampleRate = rate
        }
    },
    /** Transcribes a clip with [model]; tests pass their own to hold it. */
    private val transcribeClip: suspend (MediaSource) -> String = { source ->
        val spoken = language
        model.transcribe(source) { this.language = spoken }.text
    },
) {
    private val _state = MutableStateFlow(DictationState())
    val state: StateFlow<DictationState> = _state.asStateFlow()

    private val steps = Steps(scope, dispatcher)
    private val confined = steps.dispatcher
    private val chunks = Channel<ShortArray>(Channel.UNLIMITED)

    /** Where a dictation is in its life. It only moves on: see [become]. */
    private sealed interface Life {
        data object New : Life

        /** The microphone is on, or was until it ended by itself; [gaveUp] when that was for want of speech. */
        class Listening(var gaveUp: Boolean = false) : Life

        class Failed(val why: RecordingFailure) : Life

        /** Asked to finish: [answer] is how it ended. */
        class Writing(val answer: Deferred<DictationResult>) : Life

        data object Discarded : Life
    }

    private var life: Life = Life.New

    private fun become(next: Life) {
        val allowed =
            when (life) {
                // finished before it started: nothing was heard
                Life.New -> {
                    next is Life.Listening || next is Life.Failed || next is Life.Writing ||
                        next == Life.Discarded
                }

                is Life.Listening -> {
                    next is Life.Writing || next is Life.Failed || next == Life.Discarded
                }

                is Life.Failed -> {
                    next is Life.Writing || next == Life.Discarded
                }

                is Life.Writing -> {
                    next == Life.Discarded
                }

                Life.Discarded -> {
                    false
                }
            }
        check(allowed) { "a dictation can't go from $life to $next" }
        life = next
    }

    private var reader: Job? = null
    private var processor: Job? = null
    private var connector: Job? = null

    // the one word the actor sends the reader: stop after the block being read, which is kept
    private val recording = MutableStateFlow(true)
    private var onFailure: (RecordingFailure) -> Unit = {}
    private var onEnd: (ListeningEnd) -> Unit = {}

    // the recording, as the processor has taken it
    private var rate = 0
    private var samples = 0L

    /** How what is said is written down now: one way at a time, each handing on to the next. */
    private var writer: Writer = Connecting()

    // upstream starts it true: until a piece is cut, what was said counts as speech
    private var speechSinceCut = true
    private val pauses = PauseDetector.forPieces(VoiceRecorder.BLOCK_MS)

    // where listening ends by itself (D193)
    private val end = DictationEnd(VoiceRecorder.BLOCK_MS)

    /** The reader's end when the recording failed: the reason travels with the channel's close. */
    private class CaptureFailed(val why: RecordingFailure) : Exception()

    /**
     * Starts listening: the microphone, the recording and the realtime session. When the microphone can't be opened or
     * the recording can't be written, [onFailure] says which and nothing goes on. When listening ends by itself, with
     * the microphone closed, [onEnd] says how, once: the owner then calls [finish], or [cancel] when nothing was said.
     * Both are called on the dictation's own thread.
     */
    fun start(onFailure: (RecordingFailure) -> Unit = {}, onEnd: (ListeningEnd) -> Unit = {}) {
        steps.run {
            if (life != Life.New) return@run
            this@Dictation.onFailure = onFailure
            this@Dictation.onEnd = onEnd
            val (source, wav) = openCapture() ?: return@run
            become(Life.Listening())
            rate = source.rate
            // the session is told the source's own rate, so its audio and the recording's agree
            connector = scope.launch(confined) { connect(source.rate) }
            processor = scope.launch(confined) { process() }
            reader = startReader(source, wav)
        }
    }

    /** The microphone and the recording, opened on [io]; null when either couldn't be, after [fail] said which. */
    private suspend fun openCapture(): Pair<SampleSource, WavWriter>? {
        var opened: Pair<SampleSource, WavWriter>? = null
        var why: RecordingFailure? = null
        try {
            // no timeout: opening the microphone and a file returns or throws, and a bound would only leak them
            withContext(io + NonCancellable) {
                val source =
                    try {
                        open()
                    } catch (ignored: Exception) {
                        // whatever stops the microphone opening is a microphone failure
                        why = RecordingFailure.Microphone
                        return@withContext
                    }
                try {
                    opened = source to WavWriter(clip, source.rate)
                } catch (ignored: Exception) {
                    // whatever the file threw, the microphone mustn't stay open
                    source.close()
                    why = RecordingFailure.Storage
                }
            }
        } catch (e: CancellationException) {
            // cancelled while they opened: what was opened is closed here, as nothing else will
            opened?.let { (source, wav) ->
                source.close()
                runCatching { wav.close() }
            }
            throw e
        }
        why?.let(::fail)
        return opened
    }

    /**
     * The reader, on [io]: each block into the recording, then to [process]. Started ATOMIC, so even one cancelled
     * before it runs takes the microphone and the file over and closes them.
     */
    @OptIn(DelicateCoroutinesApi::class)
    private fun startReader(source: SampleSource, wav: WavWriter): Job =
        scope.launch(io, start = CoroutineStart.ATOMIC) {
            try {
                wav.use {
                    source
                        .blocks(io) { recording.value }
                        .transformWhile { chunk ->
                            emit(chunk)
                            wav.millis < limitMillis
                        }.collect { chunk ->
                            wav.write(chunk)
                            chunks.send(chunk)
                        }
                }
            } catch (ignored: IOException) {
                chunks.close(CaptureFailed(RecordingFailure.Storage))
            } finally {
                chunks.close()
            }
        }

    /** Takes the reader's blocks, in order, until its end. */
    private suspend fun process() {
        try {
            for (chunk in chunks) take(chunk)
        } catch (failed: CaptureFailed) {
            fail(failed.why)
            return
        }
        // [finish] and [cancel] stop the reader themselves; any other end is the recording's own
        (life as? Life.Listening)?.let(::endedByItself)
    }

    /** The microphone is closed and nobody asked: the bar no longer says it listens, and the owner is told. */
    private fun endedByItself(listening: Life.Listening) {
        // words that came in meanwhile are kept, whatever the levels said
        val nothingSaid = listening.gaveUp && _state.value.text.isBlank()
        if (!nothingSaid) _state.update { it.copy(listening = false) }
        onEnd(if (nothingSaid) ListeningEnd.NothingSaid else ListeningEnd.WriteDown)
    }

    private fun fail(why: RecordingFailure) {
        if (life != Life.New && life !is Life.Listening) return
        become(Life.Failed(why))
        onFailure(why)
    }

    /** One block from the microphone: into the levels and the transcription. */
    private fun take(chunk: ShortArray) {
        samples += chunk.size
        val level = VoiceRecorder.level(chunk, chunk.size)
        _state.update {
            it.copy(levels = (it.levels + level).takeLast(MAX_LEVELS), millis = samples * MILLIS_PER_SECOND / rate)
        }
        writer.add(chunk)
        val db = Levels.detectorDb(chunk, chunk.size)
        val atPause = pauses.push(db)
        if (pauses.heardSpeech) speechSinceCut = true
        if (atPause && writer.cut()) speechSinceCut = false
        endIfOver(db)
    }

    /** Stops the reader, after the block it is reading, once the levels say that the person is done (D193). */
    private fun endIfOver(db: Double) {
        when (end.push(db)) {
            DictationEnd.Word.GoOn -> {
                Unit
            }

            DictationEnd.Word.Pause -> {
                recording.value = false
            }

            // a voice too quiet for the levels but not for the model is being written down: it isn't given up on
            DictationEnd.Word.NothingSaid -> {
                if (_state.value.text.isBlank()) {
                    (life as? Life.Listening)?.gaveUp = true
                    recording.value = false
                }
            }
        }
    }

    /** Opens the realtime session; a model without one goes on in pieces (upstream's HTTP fallback). */
    private suspend fun connect(sourceRate: Int) {
        val opened =
            try {
                openSession(sourceRate)
            } catch (e: CancellationException) {
                throw e
            } catch (expected: LlamaBroException) {
                null
            }
        val connecting = writer as? Connecting ?: return
        if (opened == null) {
            handOn(connecting.blocks, "")
            return
        }
        if (life !is Life.Listening) {
            opened.close()
            return
        }
        writer = Session(opened, connecting.blocks)
    }

    /**
     * Goes on in pieces from [text], with [blocks] that nothing has written down yet as the first piece: no realtime
     * session, or the one there was went away.
     */
    private fun handOn(blocks: List<ShortArray>, text: String) {
        writer = Pieces(blocks, text)
        _state.update { it.copy(route = DictationRoute.Pieces) }
    }

    private fun showText() {
        _state.update { it.copy(text = writer.text) }
    }

    /**
     * Stops listening and returns how it ended: the whole text, the last pass over the recording included (empty when
     * nothing was heard, or under a fifth of a second was); a transcription that failed with nothing written down; a
     * recording that failed; or [DictationResult.Discarded] once [cancel] has thrown it away (also when the dictation's
     * scope has ended). Calling it again returns the same answer until a [cancel], and Discarded after one.
     */
    suspend fun finish(): DictationResult {
        var answer: Deferred<DictationResult>? = null
        steps
            .run {
                answer =
                    when (val now = life) {
                        Life.Discarded -> {
                            CompletableDeferred(DictationResult.Discarded)
                        }

                        is Life.Writing -> {
                            now.answer
                        }

                        else -> {
                            val failed = now is Life.Failed
                            // the last steps run apart from the queue, so a cancel asked meanwhile still stops them
                            scope.async(confined) { stopAndWrite(failed) }.also { become(Life.Writing(it)) }
                        }
                    }
            }.join()
        val asked = answer ?: return DictationResult.Discarded
        return try {
            asked.await()
        } catch (e: CancellationException) {
            // the caller's own cancellation goes on; a cancel() of the dictation is an answer
            currentCoroutineContext().ensureActive()
            DictationResult.Discarded
        }
    }

    private suspend fun stopAndWrite(failed: Boolean): DictationResult {
        stopCapture()
        if (failed) {
            discardAll()
            return DictationResult.RecordingFailed
        }
        _state.update { it.copy(listening = false) }
        if (samples == 0L || samples * MILLIS_PER_SECOND < TAP_MILLIS * rate) {
            // a quick double tap: nothing was said, and nothing goes to the model
            discardAll()
            _state.update { it.copy(text = "") }
            return DictationResult.Heard("")
        }
        // a session still opening isn't waited for: the whole recording is transcribed now anyway
        if (writer is Connecting) connector?.cancelAndJoin() else connector?.join()
        val result = writer.finish(speechSinceCut) { transcribe(MediaSource.file(clip.path)) }
        _state.update { it.copy(text = (result as? DictationResult.Heard)?.text.orEmpty()) }
        withContext(io + NonCancellable) { clip.delete() }
        return result
    }

    /** The reader stops after the block it is reading and closes the recording; every block it read has been taken. */
    private suspend fun stopCapture() {
        recording.value = false
        reader?.join()
        // a dictation that never got to read has no reader to close it
        chunks.close()
        processor?.join()
    }

    private suspend fun transcribe(source: MediaSource): String? =
        try {
            Transcripts.clean(transcribeClip(source)).trim()
        } catch (e: CancellationException) {
            throw e
        } catch (expected: LlamaBroException) {
            null
        }

    /**
     * Stops listening and throws everything away: the session, the pieces, the recording, and the last pass when
     * [finish] is under way. Join it to wait until nothing of it holds the model any more.
     */
    fun cancel(): Job =
        steps.run {
            val finishing = (life as? Life.Writing)?.answer
            if (life != Life.Discarded) become(Life.Discarded)
            finishing?.cancelAndJoin()
            discardAll()
        }

    private suspend fun discardAll() {
        stopCapture()
        // each waited for: once this returns, no session is opening and no transcription runs, so the hold may go
        connector?.cancelAndJoin()
        writer.close()
        withContext(io + NonCancellable) { clip.delete() }
    }

    /** A way of writing down what is said. */
    private interface Writer {
        /** What it has written down so far. */
        val text: String

        fun add(block: ShortArray)

        /** A pause, where a piece can end; whether one did. */
        fun cut(): Boolean

        /** How the dictation ended, once the microphone is closed; [whole] transcribes the whole recording. */
        suspend fun finish(speechSinceCut: Boolean, whole: suspend () -> String?): DictationResult

        /** Stops all it does, and waits until nothing of it runs. */
        suspend fun close()
    }

    /** While the realtime session opens: what is said is kept, whichever way it then goes. */
    private class Connecting : Writer {
        val blocks = mutableListOf<ShortArray>()
        override val text = ""

        override fun add(block: ShortArray) {
            blocks += block
        }

        override fun cut() = false

        // no session answered: the whole recording is all there is
        override suspend fun finish(speechSinceCut: Boolean, whole: suspend () -> String?): DictationResult =
            whole()?.let { DictationResult.Heard(it) } ?: DictationResult.TranscriptionFailed

        override suspend fun close() = Unit
    }

    /**
     * Upstream's realtime session, live or per commit, given [first], what was said while it opened. When it fails or
     * the server ends it, the dictation goes on in pieces, with what it wrote and what it hadn't written yet. A live
     * session commits only at the end and doesn't say which audio its text covers, so it hands on none: the last pass
     * over the whole recording still has it.
     */
    private inner class Session(private val live: TranscriptionSession, first: List<ShortArray>) : Writer {
        private val items = LinkedHashMap<String, String>()
        private var inFlight = 0
        private var piecesCommitted = 0
        private var failedCommits = 0
        private var audioSinceCommit = false
        private val idle = MutableStateFlow(true)

        /** A per-commit session's audio by commit, oldest first, until its text is done; then what came after. */
        private val committed = ArrayDeque<List<ShortArray>>()
        private val failedAudio = mutableListOf<ShortArray>()
        private val sinceCommit = mutableListOf<ShortArray>()

        /**
         * Whether the dictation is finishing it. Its answer comes from this session from then on, so the session's end
         * is no failure to go on from; answers still owed then never come.
         */
        private var finishing = false
        private val collector: Job

        init {
            for (block in first) add(block)
            _state.update { it.copy(route = if (live.isLive) DictationRoute.Live else DictationRoute.PerPause) }
            collector = scope.launch(confined) { collect() }
        }

        override val text: String
            get() = items.values.fold("") { all, item -> Transcripts.join(all, Transcripts.clean(item).trim()) }

        override fun add(block: ShortArray) {
            live.append(block)
            audioSinceCommit = true
            if (!live.isLive) sinceCommit += block
        }

        override fun cut(): Boolean {
            if (live.isLive || !audioSinceCommit || inFlight > 0) return false
            commit()
            piecesCommitted++
            live.commit()
            return true
        }

        private fun commit() {
            audioSinceCommit = false
            inFlight++
            idle.value = false
            committed += sinceCommit.toList()
            sinceCommit.clear()
        }

        private suspend fun collect() {
            try {
                live.events.collect(::onEvent)
            } catch (e: CancellationException) {
                throw e
            } catch (expected: LlamaBroException) {
                // the session failed (the model closed under it): as below
            }
            if (finishing) {
                // ended as the dictation finishes: what it wrote is the answer, and a commit still out has failed
                failedCommits += inFlight
                inFlight = 0
                idle.value = true
            } else if (writer === this) {
                // the server ended it, or it failed: what it wrote stands, and the rest goes in pieces
                live.close()
                handOn(if (live.isLive) emptyList() else unwritten(), text)
            }
        }

        /** What it was given and hasn't written down: commits not answered or failed, and what came after. */
        private fun unwritten(): List<ShortArray> = failedAudio + committed.flatten() + sinceCommit

        private fun onEvent(event: TranscriptionEvent) {
            when (event) {
                is TranscriptionEvent.Text -> {
                    items[event.itemId] = items[event.itemId].orEmpty() + event.delta
                    showText()
                }

                is TranscriptionEvent.Done -> {
                    items[event.itemId] = event.transcript
                    committed.removeFirstOrNull()
                    settle()
                    showText()
                }

                is TranscriptionEvent.Error -> {
                    // while a commit is out, the answer to it: nothing is on its way for it, and unless the commit was
                    // empty, its transcription failed. An error with no commit out (a bad event) answers none
                    if (inFlight > 0) {
                        val audio = committed.removeFirstOrNull().orEmpty()
                        if (event.type != COMMIT_EMPTY) {
                            failedCommits++
                            failedAudio += audio
                        }
                        settle()
                    }
                }

                else -> {
                    Unit
                }
            }
        }

        private fun settle() {
            inFlight = (inFlight - 1).coerceAtLeast(0)
            if (inFlight == 0) idle.value = true
        }

        override suspend fun finish(speechSinceCut: Boolean, whole: suspend () -> String?): DictationResult {
            finishing = true
            // more than one piece: the text was cut at pauses, maybe inside a sentence
            val split = !live.isLive && piecesCommitted + (if (speechSinceCut) 1 else 0) > 1
            val pieces = lastPiece(speechSinceCut)
            val all = if (split) whole() else null
            return when {
                !all.isNullOrBlank() -> DictationResult.Heard(all)

                pieces.isNotBlank() -> DictationResult.Heard(pieces)

                // nothing written down, and a pass failed: the whole one, or (with none) a commit the session answered
                // with an error. A whole pass that succeeded is trusted, empty or not
                split && all == null -> DictationResult.TranscriptionFailed

                !split && failedCommits > 0 -> DictationResult.TranscriptionFailed

                else -> DictationResult.Heard(pieces)
            }
        }

        /**
         * The last piece and the text of all of them. A silent rest is left out: a model may hear a word in silence.
         */
        private suspend fun lastPiece(speechSinceCut: Boolean): String {
            withTimeoutOrNull(finishMillis) {
                idle.first { it }
                val commitRest = live.isLive || speechSinceCut || text.isEmpty()
                if (audioSinceCommit && commitRest) {
                    commit()
                    live.finish()
                    idle.first { it }
                }
            }
            close()
            return text
        }

        override suspend fun close() {
            finishing = true
            collector.cancelAndJoin()
            live.close()
        }
    }

    /** Each piece, cut at a pause, goes to `transcribe` (upstream's HTTP fallback), from [first] on. */
    private inner class Pieces(first: List<ShortArray>, override var text: String) : Writer {
        private val piece = ByteArrayOutputStream()
        private var job: Job? = null

        init {
            for (block in first) add(block)
        }

        override fun add(block: ShortArray) {
            piece.write(Wav.bytes(block))
        }

        override fun cut(): Boolean {
            if (job?.isActive == true || piece.size() == 0) return false
            val wavBytes = Wav.file(piece.toByteArray(), rate)
            piece.reset()
            job =
                scope.launch(confined) {
                    val written = transcribe(MediaSource.bytes(wavBytes)) ?: return@launch
                    text = Transcripts.join(text, written)
                    showText()
                }
            return true
        }

        override suspend fun finish(speechSinceCut: Boolean, whole: suspend () -> String?): DictationResult {
            // the whole clip now, punctuated by meaning; a piece still on its way would hold the model up
            job?.cancel()
            val all = whole()
            return when {
                all != null -> DictationResult.Heard(all)
                text.isNotEmpty() -> DictationResult.Heard(text)
                else -> DictationResult.TranscriptionFailed
            }
        }

        override suspend fun close() {
            job?.cancelAndJoin()
        }
    }

    companion object {
        /** Final commit until the last completed event (upstream's VOICE_REALTIME_TIMEOUTS.FINISH_MS). */
        const val FINISH_MILLIS = 20_000L

        /** The levels the bar's strip can draw; older ones scroll off. */
        const val MAX_LEVELS = 200

        /** Under a fifth of a second is a tap, not something said (as in voice mode). */
        private const val TAP_MILLIS = 200L

        /** Upstream's refusal of a commit with no audio in it: nothing was said, nothing failed. */
        private const val COMMIT_EMPTY = "input_audio_buffer_commit_empty"
    }
}
