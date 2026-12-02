package com.suhel.llamabro.demo.chat

import android.util.Log
import com.suhel.llamabro.hub.HfModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.coroutines.ContinuationInterceptor

/** What a chat is doing. */
internal sealed interface TurnState {
    data object Idle : TurnState

    /** [message] is being answered; [afterChange] as part of the change before it, which a send waits for (F188). */
    data class Answering(val message: Long, val afterChange: Boolean) : TurnState

    /** A cut reply is being continued. */
    data object Continuing : TurnState

    /** An edit, a regenerate or a switch is under way, or asked for; [stopping] while the turn before it still ends. */
    data class Changing(val stopping: Boolean) : TurnState

    /** The chat is being deleted: nothing more happens in it. */
    data object Ended : TurnState

    /** Whether a turn is under way, from its load to its end. */
    val isBusy: Boolean get() = this is Answering || this == Continuing || this == Changing(stopping = true)

    /** Whether a message sent now waits for what the chat is doing. */
    val holdsSends: Boolean get() = this is Changing || (this is Answering && afterChange)
}

/** An open screen's part in its chat's turns: it answers them, with what it shows and knows. */
internal interface Answerer {
    /** The next message to answer, but for the one with id [skipped]; null when there is none it can answer now. */
    suspend fun next(skipped: Long?): Waiting?
}

/** A message that waits; [answer] answers it, and runs its argument once the reply's row exists. */
internal class Waiting(val message: Long, val answer: suspend (onReply: () -> Unit) -> Unit)

/**
 * The one owner of a chat's turns, whichever screens it is open on: what is asked of the chat happens here one thing at
 * a time. It runs on the app's [scope], so a change that has begun ends also when its screen is left. Its fields are
 * touched only on [dispatcher], one thread at a time, which the chat's screens share, unless they say otherwise.
 *
 * A round of [work] makes the changes asked for, then continues a reply, then answers the messages that wait, oldest
 * first, while a screen is there to answer them. A change stops the turn under way; anything else waits for it.
 */
internal class ChatTurns(scope: CoroutineScope, private val holdBackTitles: suspend (suspend () -> Unit) -> Unit) {
    val dispatcher: CoroutineDispatcher =
        (scope.coroutineContext[ContinuationInterceptor] as? CoroutineDispatcher ?: Dispatchers.Default)
            .limitedParallelism(1)
    private val scope = CoroutineScope(scope.coroutineContext + dispatcher)

    // the screens' writes: a choice ([choose]) and the lookup's answer ([lookedUp])
    private val _model = MutableStateFlow<ModelChoice>(ModelChoice.Unknown)

    /** The chat's model; its screens share it, so each sees a switch made on another. */
    val model: StateFlow<ModelChoice> = _model.asStateFlow()

    /** The first send or a switch chose [key]. */
    fun choose(key: HfModel) {
        _model.value = ModelChoice.Chosen(key)
    }

    /** The lookup found [found]; a key chosen meanwhile stands. */
    fun lookedUp(found: HfModel?) = _model.update { it.lookedUp(found) }

    // its own source
    private val _state = MutableStateFlow<TurnState>(TurnState.Idle)
    val state: StateFlow<TurnState> = _state.asStateFlow()

    /** Held while a message is stored and while a change is made, so that a change never takes away a newer message. */
    val rows = Mutex()

    /** The open screens, the newest last. Any thread. */
    private val answerers = CopyOnWriteArrayList<Answerer>()

    /** A turn under way, answering [message] (null: a continue), by the screen [by]. */
    private class Turn(val job: Job, val message: Long?, val by: Answerer)

    /** A reply to continue from the screen [by]: [prepare] gives the turn, or null for none. */
    private class Continue(val by: Answerer, val prepare: suspend () -> (suspend () -> Unit)?)

    /** Volatile, as [stop] and [leave] cancel it from any thread. */
    @Volatile private var turn: Turn? = null

    /**
     * The message whose turn was stopped, by id, until the person sends, changes the chat or tries again: every other
     * one is answered as before. Without it, the next look at what waits would start it again. Any thread.
     */
    @Volatile private var skipped: Long? = null

    private class Change(val make: suspend () -> Boolean) {
        val made = CompletableDeferred<Boolean>()
    }

    private val changes = ArrayDeque<Change>()
    private val continues = ArrayDeque<Continue>()

    /** Whether [work] runs, and whether something was asked since its round began. */
    private val working = MutableStateFlow(false)
    private var again = false

    /** [answerer]'s screen opened. */
    fun join(answerer: Answerer) {
        answerers += answerer
    }

    /**
     * [answerer]'s screen was left: the turn it answers stops, which skips no message, and another open screen of the
     * chat goes on with what waits.
     */
    fun leave(answerer: Answerer) {
        answerers -= answerer
        turn?.takeIf { it.by === answerer }?.job?.cancel()
        wake()
    }

    /** Stops the turn under way, and starts its message's again only as [skipped] says. */
    fun stop() {
        val current = turn ?: return
        current.message?.let { skipped = it }
        current.job.cancel()
    }

    /** Looks for something to do: what waits can perhaps be answered now. */
    fun wake() {
        scope.launch { work() }
    }

    /** The person asks for everything that waits, the [skipped] message too. */
    fun unskip() {
        skipped = null
    }

    /**
     * Makes a change to the chat's rows or model with [make], alone and after the turn under way is stopped. The
     * answer is what [make] says: whether it changed anything. If it did, what waits is answered. If not, what waits
     * is left as after a Stop. An ended chat makes none, and the answer is false. A failure of [make] is the answer's.
     */
    fun change(make: suspend () -> Boolean): Deferred<Boolean> {
        val change = Change(make)
        scope.launch {
            if (_state.value == TurnState.Ended) {
                change.made.complete(false)
            } else {
                changes += change
                // the reply it would continue may be about to go
                continues.clear()
                become(TurnState.Changing(stopping = turn != null))
                turn?.job?.cancel()
                work()
            }
        }
        return change.made
    }

    /** Continues a reply on [by]'s screen: [prepare], once no turn is under way, gives the turn, or null for none. */
    fun continueReply(by: Answerer, prepare: suspend () -> (suspend () -> Unit)?) {
        scope.launch {
            if (!_state.value.holdsSends && _state.value != TurnState.Ended) {
                continues += Continue(by, prepare)
                work()
            }
        }
    }

    /** Waits until a message may be stored without landing among the rows of a change (F188). */
    suspend fun awaitChanges() {
        state.first { !it.holdsSends }
    }

    /** The chat is being deleted: stops its turn and waits until nothing more is written to it. */
    suspend fun end() {
        withContext(dispatcher) {
            become(TurnState.Ended)
            continues.clear()
            while (changes.isNotEmpty()) changes.removeFirst().made.complete(false)
            turn?.job?.cancel()
        }
        working.first { !it }
        rows.withLock { }
    }

    private fun become(next: TurnState) {
        if (_state.value != TurnState.Ended) _state.value = next
    }

    private suspend fun work() {
        again = true
        if (working.value) return
        working.value = true
        try {
            while (again) {
                again = false
                round()
                // nothing suspends between this and the next look, so what is asked is either seen here or starts work
                if (changes.isEmpty()) become(TurnState.Idle)
            }
        } finally {
            working.value = false
            // a round that failed must not keep what was asked, or the sends that wait for it
            if (changes.isEmpty()) become(TurnState.Idle) else wake()
        }
    }

    private suspend fun round() {
        if (changes.isNotEmpty()) {
            holdBackTitles { if (makeChanges()) answerWaiting(afterChange = true) }
            return
        }
        while (continues.isNotEmpty() && changes.isEmpty()) {
            val next = continues.removeFirst()
            val turn = next.prepare()
            if (turn != null && changes.isEmpty()) run(TurnState.Continuing, null, next.by, turn)
        }
        if (changes.isEmpty()) answerWaiting(afterChange = false)
    }

    /** Makes every change asked for; whether any changed something. */
    private suspend fun makeChanges(): Boolean {
        var changed = false
        while (changes.isNotEmpty()) {
            become(TurnState.Changing(stopping = false))
            val change = changes.removeFirst()
            try {
                val made = rows.withLock { _state.value != TurnState.Ended && change.make() }
                if (made) {
                    skipped = null
                    changed = true
                }
                change.made.complete(made)
            } catch (e: CancellationException) {
                change.made.completeExceptionally(e)
                throw e
            } catch (
                @Suppress("TooGenericExceptionCaught") e: Exception,
            ) {
                // whoever asked is told; the next change is still made
                Log.w("ChatTurns", "a change failed: ${e.javaClass.simpleName}")
                change.made.completeExceptionally(e)
            }
        }
        return changed
    }

    /**
     * Answers the messages that wait, one after another, until a turn ends without a reply (a Stop or a failure while
     * its model loads) or a change is asked for.
     */
    private suspend fun answerWaiting(afterChange: Boolean) {
        val first = next() ?: return
        holdBackTitles {
            var waits: Pair<Answerer, Waiting>? = first
            while (waits != null) {
                waits = if (answer(waits.first, waits.second, afterChange)) next() else null
            }
        }
    }

    /** Answers [waiting] on [by]'s screen; whether it has a reply. */
    private suspend fun answer(by: Answerer, waiting: Waiting, afterChange: Boolean): Boolean {
        // the rows were read meanwhile; from here nothing suspends until the turn can be cancelled
        if (!mayAnswer(waiting.message)) return false
        var replied = false
        run(TurnState.Answering(waiting.message, afterChange), waiting.message, by) {
            waiting.answer { replied = true }
        }
        if (changes.isEmpty()) become(if (afterChange) TurnState.Changing(stopping = false) else TurnState.Idle)
        return replied
    }

    private fun mayAnswer(message: Long): Boolean =
        changes.isEmpty() && _state.value != TurnState.Ended && message != skipped

    /** The next message and the screen that answers it: the newest one that can. */
    private suspend fun next(): Pair<Answerer, Waiting>? {
        for (answerer in answerers.reversed()) {
            if (changes.isNotEmpty() || _state.value == TurnState.Ended) return null
            answerer.next(skipped)?.let { return answerer to it }
        }
        return null
    }

    /**
     * Runs [block] as the turn that [stop], [leave] and a change cancel, and waits until it has ended, its stopped
     * reply saved.
     */
    private suspend fun run(state: TurnState, message: Long?, by: Answerer, block: suspend () -> Unit) {
        // known before the chat says it runs: a stop from any thread that sees it running finds it
        val job = scope.launch(start = CoroutineStart.LAZY) { block() }
        turn = Turn(job, message, by)
        become(state)
        // it starts once this suspends, so what follows comes first
        job.start()
        // its screen may have been left just before it could see this turn
        if (by !in answerers || _state.value == TurnState.Ended) job.cancel()
        withContext(NonCancellable) { job.join() }
        turn = null
    }
}
