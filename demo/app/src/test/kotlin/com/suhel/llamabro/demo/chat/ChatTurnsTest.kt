package com.suhel.llamabro.demo.chat

import com.suhel.llamabro.demo.eventually
import com.suhel.llamabro.demo.letAWrongActionLand
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.concurrent.thread

/** The owner of a chat's turns on its own, at the moments a whole chat can't be held at. */
class ChatTurnsTest {
    /** What nothing else caught, as the app's scope has a handler that logs it; uncaught, it would fail another test. */
    private val failures = CopyOnWriteArrayList<Throwable>()
    private val scope =
        CoroutineScope(SupervisorJob() + Dispatchers.Default + CoroutineExceptionHandler { _, e -> failures += e })
    private val turns = ChatTurns(scope) { it() }

    @After fun stop() {
        scope.cancel()
        assertEquals(emptyList<Throwable>(), failures.toList())
    }

    /** A screen with one message, 1, which waits until it has a reply; its turn runs [answer]. */
    private inner class Screen(val answer: suspend () -> Unit) : Answerer {
        /** What it was asked to skip, each time it was asked. */
        val skips = CopyOnWriteArrayList<Long?>()
        val answers = CopyOnWriteArrayList<Long>()

        /** Runs as it looks for its message. */
        @Volatile var looking: () -> Unit = {}

        override suspend fun next(skipped: Long?): Waiting? {
            skips += skipped
            looking()
            return if (skipped == MESSAGE) {
                null
            } else {
                Waiting(MESSAGE) {
                    answers += MESSAGE
                    answer()
                }
            }
        }
    }

    private suspend fun idle() =
        eventually("idle") { turns.state.value == TurnState.Idle }.also { letAWrongActionLand() }

    /** A screen whose message's turn was stopped while its model loaded. */
    private suspend fun stopped(): Screen {
        val screen = Screen { awaitCancellation() }
        turns.join(screen)
        turns.wake()
        eventually("its turn runs") { screen.answers.size == 1 }
        turns.stop()
        idle()
        return screen
    }

    @Test fun aStopTheMomentTheChatSaysItAnswersIsNeverLost() =
        runBlocking {
            // a stop from another thread (the reply notification's) right as the state turns: each round one stop,
            // sent the moment the state says Answering, must end the turn
            repeat(STOP_ROUNDS) { round ->
                val chat = ChatTurns(scope) { it() }
                val screen = Screen { awaitCancellation() }
                val stopper =
                    thread {
                        while (chat.state.value !is TurnState.Answering) Thread.onSpinWait()
                        chat.stop()
                    }
                chat.join(screen)
                chat.wake()
                stopper.join()
                eventually("round $round: the stop ended the turn") { chat.state.value == TurnState.Idle }
                chat.leave(screen)
            }
        }

    @Test fun aScreenLeftAsItsTurnStartsAnswersNothing() =
        runBlocking {
            val screen = Screen { awaitCancellation() }
            screen.looking = { turns.leave(screen) }
            turns.join(screen)
            turns.wake()
            eventually("it was asked") { screen.skips.isNotEmpty() }
            idle()
            assertEquals(emptyList<Long>(), screen.answers.toList())
        }

    @Test fun aStoppedMessageIsAnsweredAfterAChangeAndLeftAloneByOneThatChangesNothing() =
        runBlocking {
            val screen = stopped()
            val asked = screen.skips.size
            assertFalse(turns.change { false }.await())
            idle()
            assertEquals("nothing looked for what waits", asked, screen.skips.size)

            turns.wake()
            eventually("it was asked") { screen.skips.size > asked }
            assertEquals("still skipped", MESSAGE, screen.skips.last())

            assertTrue(turns.change { true }.await())
            eventually("its turn runs again") { screen.answers.size == 2 }
            assertEquals(null, screen.skips.last())
        }

    @Test fun deletingWaitsForTheChangeUnderWayAndMakesNoOther() =
        runBlocking {
            val making = CompletableDeferred<Unit>()
            val make = CompletableDeferred<Unit>()
            val first =
                turns.change {
                    making.complete(Unit)
                    make.await()
                    true
                }
            making.await()
            var second = false
            val next = turns.change { true.also { second = true } }
            val ended = async { turns.end() }
            assertFalse("a change that waited isn't made", next.await())
            letAWrongActionLand()
            assertFalse("the change may still write", ended.isCompleted)
            make.complete(Unit)
            withTimeout(TIMEOUT) { ended.await() }
            assertTrue(first.await())
            assertFalse("nor is one asked for later", turns.change { true.also { second = true } }.await())
            assertFalse(second)
            assertEquals(TurnState.Ended, turns.state.value)
        }

    @Test fun deletingWaitsForTheStoppedReplyToBeSaved() =
        runBlocking {
            val saving = CompletableDeferred<Unit>()
            val save = CompletableDeferred<Unit>()
            val screen =
                Screen {
                    try {
                        awaitCancellation()
                    } finally {
                        withContext(NonCancellable) {
                            saving.complete(Unit)
                            save.await()
                        }
                    }
                }
            turns.join(screen)
            turns.wake()
            eventually("its turn runs") { screen.answers.size == 1 }
            val ended = async { turns.end() }
            withTimeout(TIMEOUT) { saving.await() }
            letAWrongActionLand()
            assertFalse("the reply may still write", ended.isCompleted)
            save.complete(Unit)
            withTimeout(TIMEOUT) { ended.await() }
        }

    @Test fun deletingWaitsForAMessageBeingStored() =
        runBlocking {
            val storing = CompletableDeferred<Unit>()
            val store = CompletableDeferred<Unit>()
            val stored =
                async {
                    turns.rows.withLock {
                        storing.complete(Unit)
                        store.await()
                    }
                }
            storing.await()
            val ended = async { turns.end() }
            letAWrongActionLand()
            assertFalse("it may still write", ended.isCompleted)
            store.complete(Unit)
            withTimeout(TIMEOUT) { ended.await() }
            stored.await()
        }

    @Test fun aChangeThatFailsTellsWhoAskedAndHoldsNothingUp() =
        runBlocking {
            val failed = turns.change { throw IOException("the disk is full") }
            val error = runCatching { withTimeout(TIMEOUT) { failed.await() } }.exceptionOrNull()
            assertTrue("$error", error is IOException)
            assertTrue("the next one is made", withTimeout(TIMEOUT) { turns.change { true }.await() })
            withTimeout(TIMEOUT) { turns.awaitChanges() }
        }

    @Test fun aLookThatFailsHoldsNothingUp() =
        runBlocking {
            val broken = Screen { }
            broken.looking = { throw IOException("the disk is full") }
            turns.join(broken)
            turns.wake()
            eventually("it was asked") { broken.skips.isNotEmpty() }
            eventually("the app's handler has it") { failures.isNotEmpty() }
            turns.leave(broken)
            assertTrue(withTimeout(TIMEOUT) { turns.change { true }.await() })
            idle()
            assertTrue("$failures", failures.single() is IOException)
            failures.clear()
        }

    private companion object {
        const val MESSAGE = 1L
        const val TIMEOUT = 10_000L
    }
}

/** Enough rounds that a stop landing between the state and the turn would be caught. */
private const val STOP_ROUNDS = 300
