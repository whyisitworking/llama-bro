package com.suhel.llamabro.demo.voice

import com.suhel.llamabro.demo.audio.EchoGuard
import com.suhel.llamabro.demo.audio.TurnDetector
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The hands-free ear (D147) on synthetic levels: each block's samples are a marker, its level is given apart. */
class HandsFreeEarTest {
    private val block = HandsFreeEar.BLOCK_MS

    /** [ms] of blocks marked [marker] at [db] (the speaker at [playbackDb]); every word the ear said, Nothing left out. */
    private fun HandsFreeEar.hear(
        marker: Short,
        db: Double,
        ms: Int,
        playbackDb: Double = -120.0,
    ): List<HandsFreeEar.Word> =
        (0 until ms step block)
            .map { take(ShortArray(4) { marker }, db, playbackDb) }
            .filter { it != HandsFreeEar.Word.Nothing }

    private fun List<ShortArray>.markers(): List<Short> = map { it.first() }

    @Test fun anInterruptionKeepsOnlyItsSpeechAndItsOnsetNotTheReplyBeforeIt() {
        val ear = HandsFreeEar(floorDb = -50.0)
        ear.watching = true
        // the reply's echo, 10 dB under what plays: the warm-up, then a while longer
        assertEquals(emptyList<HandsFreeEar.Word>(), ear.hear(ECHO, -30.0, EchoGuard.ECHO_WARM_UP_MS + 1_000, -20.0))
        val words = ear.hear(SPEECH, -5.0, TurnDetector.INTERRUPT_SPEECH_MS, -20.0)
        assertEquals(listOf(HandsFreeEar.Word.Start), words)
        // what went before the speech is two blocks of onset at most, not the 700 ms kept before a turn
        val sent = ear.turn!!.blocks.markers()
        assertEquals(TurnDetector.INTERRUPT_SPEECH_MS / block, sent.count { it == SPEECH })
        assertTrue("$sent", sent.count { it == ECHO } <= HandsFreeEar.ONSET_BLOCKS)
    }

    @Test fun whatWasKeptBeforeGoesWhenAReplyStartsOrEnds() {
        val ear = HandsFreeEar(floorDb = -50.0)
        ear.hear(ROOM, -50.0, 300)
        ear.watching = true
        ear.hear(ECHO, -30.0, 300, -20.0)
        ear.watching = false
        assertEquals(listOf(HandsFreeEar.Word.Start), ear.hear(SPEECH, -15.0, TurnDetector.START_SPEECH_MS))
        assertEquals(
            listOf(SPEECH),
            ear.turn!!
                .blocks
                .markers()
                .distinct(),
        )
    }

    @Test fun speechInTheFirstBlockAfterAReplyStartsATurnWithItsFirstWords() {
        // the floor the last ear heard: the first block of speech counts
        val ear = HandsFreeEar(floorDb = -50.0)
        assertEquals(listOf(HandsFreeEar.Word.Start), ear.hear(SPEECH, -15.0, TurnDetector.START_SPEECH_MS))
        assertEquals(TurnDetector.START_SPEECH_MS / block, ear.turn!!.blocks.size)
        // without it, the first level is taken for the room, and the same speech starts nothing
        val fresh = HandsFreeEar()
        assertEquals(emptyList<HandsFreeEar.Word>(), fresh.hear(SPEECH, -15.0, TurnDetector.START_SPEECH_MS))
    }

    @Test fun aTurnWithTooLittleSpeechIsDroppedAndTheSessionHearsNothing() {
        val ear = HandsFreeEar(floorDb = -50.0)
        ear.hear(ROOM, -50.0, 500)
        // a burst just long enough to start a turn, under the speech a turn needs, then the pause
        assertEquals(listOf(HandsFreeEar.Word.Start), ear.hear(SPEECH, -15.0, TurnDetector.START_SPEECH_MS))
        val words = ear.hear(ROOM, -50.0, TurnDetector.END_PAUSE_MS)
        assertEquals(listOf(HandsFreeEar.Word.Discard), words)
        assertEquals(emptyList<ShortArray>(), ear.flush())
        assertNull(ear.heard())
    }

    @Test fun aNoiseThatSwitchesOnIsJudgedAgainstItselfNotTheQuietBeforeIt() {
        val ear = HandsFreeEar(floorDb = -50.0)
        ear.hear(ROOM, -50.0, 500)
        // a fan comes on, steady and far above the room the floor knew
        assertEquals(listOf(HandsFreeEar.Word.Start), ear.hear(NOISE, -25.0, TurnDetector.START_SPEECH_MS))
        ear.hear(NOISE, -25.0, 3_000)
        assertEquals(emptyList<ShortArray>(), ear.flush())
    }

    @Test fun aTurnWithEnoughSpeechGoesToTheSessionAndEndsAtThePause() {
        val ear = HandsFreeEar(floorDb = -50.0)
        ear.hear(ROOM, -50.0, 300)
        ear.hear(SPEECH, -15.0, 600)
        assertEquals(listOf(HandsFreeEar.Word.End), ear.hear(ROOM, -50.0, TurnDetector.END_PAUSE_MS))
        assertTrue(ear.flush().isNotEmpty())
        val turn = ear.heard()!!
        // read ahead of the steps after the end: one block more at most
        ear.take(ShortArray(4) { ROOM }, -50.0, decide = false)
        ear.take(ShortArray(4) { ROOM }, -50.0, decide = false)
        assertEquals(300 / block + 600 / block + TurnDetector.END_PAUSE_MS / block + 1, turn.blocks.size)
    }

    @Test fun threeTurnsOfNoiseInARowGiveUp() {
        val ear = HandsFreeEar(floorDb = -50.0)
        val words =
            (1..HandsFreeEar.MAX_DISCARDS).flatMap {
                ear.hear(ROOM, -50.0, 500) +
                    ear.hear(SPEECH, -15.0, TurnDetector.START_SPEECH_MS) +
                    ear.hear(ROOM, -50.0, TurnDetector.END_PAUSE_MS)
            }
        assertEquals(HandsFreeEar.Word.Noisy, words.last())
        assertEquals(HandsFreeEar.MAX_DISCARDS - 1, words.count { it == HandsFreeEar.Word.Discard })
    }

    @Test fun twoMinutesWithNoTurnGiveUp() {
        val ear = HandsFreeEar(floorDb = -50.0)
        assertEquals(emptyList<HandsFreeEar.Word>(), ear.hear(ROOM, -50.0, HandsFreeEar.IDLE_MS - block))
        assertEquals(listOf(HandsFreeEar.Word.Quiet), ear.hear(ROOM, -50.0, block))
    }

    @Test fun underAReplyTheWaitIsNotCounted() {
        val ear = HandsFreeEar(floorDb = -50.0)
        ear.watching = true
        assertEquals(emptyList<HandsFreeEar.Word>(), ear.hear(ROOM, -50.0, HandsFreeEar.IDLE_MS, -20.0))
    }

    @Test fun isConfirmedOnlyAfterEnoughSpeech() {
        val ear = HandsFreeEar(floorDb = -50.0)
        assertFalse(ear.isConfirmed)
        ear.hear(ROOM, -50.0, 500)
        assertEquals(listOf(HandsFreeEar.Word.Start), ear.hear(SPEECH, -15.0, TurnDetector.START_SPEECH_MS))
        // started, but not yet enough speech to be the person's: a mute would drop it
        assertFalse(ear.isConfirmed)
        ear.hear(SPEECH, -15.0, 600)
        // judged against the turn's own floor, so the breath after the speech is what shows it stands out
        ear.hear(ROOM, -50.0, block)
        assertTrue(ear.isConfirmed)
    }

    @Test fun droppingAnUnconfirmedTurnLeavesAConfirmedOneAlone() {
        val ear = HandsFreeEar(floorDb = -50.0)
        ear.hear(ROOM, -50.0, 500)
        ear.hear(SPEECH, -15.0, TurnDetector.START_SPEECH_MS + 600)
        ear.hear(ROOM, -50.0, block)
        assertTrue(ear.isConfirmed)
        val blocks = ear.turn!!.blocks.size
        ear.dropUnconfirmedTurn()
        assertTrue(ear.isConfirmed)
        assertEquals(blocks, ear.turn!!.blocks.size)
    }

    @Test fun afterADroppedTurnAFreshOneStartsBehindTheEchoGuardAndIsNoDiscard() {
        val ear = HandsFreeEar(floorDb = -50.0)
        ear.hear(ROOM, -50.0, 500)
        assertEquals(listOf(HandsFreeEar.Word.Start), ear.hear(SPEECH, -15.0, TurnDetector.START_SPEECH_MS))
        ear.dropUnconfirmedTurn()
        assertNull(ear.turn)
        ear.watching = true
        // the reply's echo through the warm-up and a while longer: no word, and no turn of the burst's
        assertEquals(emptyList<HandsFreeEar.Word>(), ear.hear(ECHO, -30.0, EchoGuard.ECHO_WARM_UP_MS + 1_000, -20.0))
        assertEquals(
            listOf(HandsFreeEar.Word.Start),
            ear.hear(SPEECH, -5.0, TurnDetector.INTERRUPT_SPEECH_MS, -20.0),
        )
    }

    @Test fun droppedTurnsAreNotCountedAsNoise() {
        val ear = HandsFreeEar(floorDb = -50.0)
        repeat(HandsFreeEar.MAX_DISCARDS) {
            ear.hear(ROOM, -50.0, 500)
            assertEquals(listOf(HandsFreeEar.Word.Start), ear.hear(SPEECH, -15.0, TurnDetector.START_SPEECH_MS))
            ear.dropUnconfirmedTurn()
        }
        // one burst that ends by itself is the first discard: the ear has not given up
        ear.hear(ROOM, -50.0, 500)
        assertEquals(listOf(HandsFreeEar.Word.Start), ear.hear(SPEECH, -15.0, TurnDetector.START_SPEECH_MS))
        assertEquals(listOf(HandsFreeEar.Word.Discard), ear.hear(ROOM, -50.0, TurnDetector.END_PAUSE_MS))
    }

    private companion object {
        const val ROOM: Short = 1
        const val ECHO: Short = 2
        const val SPEECH: Short = 3
        const val NOISE: Short = 4
    }
}
