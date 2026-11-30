package com.suhel.llamabro.demo.audio

import com.suhel.llamabro.demo.audio.DictationEnd.Word
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** What a recording's own levels say (D192, D193): whether something was said, and when a dictation is over. */
class SpokenTest {
    private val blockMs = 50

    private fun spoken(vararg parts: Pair<Double, Int>) =
        Spoken(blockMs).apply { for ((db, blocks) in parts) repeat(blocks) { push(db) } }

    /** What each block made of a dictation, in order. */
    private fun words(vararg parts: Pair<Double, Int>): List<Word> {
        val end = DictationEnd(blockMs)
        return parts.flatMap { (db, blocks) -> List(blocks) { end.push(db) } }
    }

    @Test fun threeHundredMillisecondsOfSpeechIsSomethingSaid() {
        assertFalse(spoken(QUIET to 10, LOUD to 5).isSpoken)
        assertTrue(spoken(QUIET to 10, LOUD to 6).isSpoken)
    }

    @Test fun silenceAndASteadyNoiseAreNothingSaid() {
        assertFalse(Spoken(blockMs).isSpoken)
        assertFalse(spoken(QUIET to 100).isSpoken)
        assertFalse("a fan", spoken(-35.0 to 100).isSpoken)
    }

    @Test fun speechFromTheFirstBlockCountsOnceTheRoomIsHeard() {
        assertTrue(spoken(LOUD to 10, QUIET to 1).isSpoken)
    }

    @Test fun aLevelFromBeforeDoesNotSetTheFloor() {
        val meter = Spoken(blockMs)
        repeat(10) { meter.pushBefore(QUIET) }
        repeat(10) { meter.push(-35.0) }
        assertFalse("a noise that switched on is judged against itself", meter.isSpoken)
    }

    @Test fun aLevelBetweenQuietAndSpeechNeitherAddsToThePauseNorBreaksIt() {
        val meter = spoken(QUIET to 10, LOUD to 10, QUIET to 4, MURMUR to 10, QUIET to 2)
        assertEquals(6 * blockMs, meter.quietMs)
        assertEquals(16 * blockMs, meter.sinceSpeechMs)
    }

    @Test fun aDictationEndsASecondAndAHalfAfterTheSpeech() {
        val words = words(QUIET to 10, LOUD to 10, QUIET to 30)
        assertTrue(words.dropLast(1).all { it == Word.GoOn })
        assertEquals(Word.Pause, words.last())
    }

    @Test fun aPauseToThinkDoesNotEndIt() {
        assertTrue(words(QUIET to 10, LOUD to 10, QUIET to 29, LOUD to 10, QUIET to 29).all { it == Word.GoOn })
    }

    @Test fun someoneAlreadyTalkingWhenItOpensIsHeardToEnd() {
        val words = words(LOUD to 40, QUIET to 30)
        assertTrue(words.dropLast(1).all { it == Word.GoOn })
        assertEquals(Word.Pause, words.last())
    }

    @Test fun aDictationGivesUpAfterTenSecondsOfNothing() {
        val words = words(QUIET to 200)
        assertTrue(words.dropLast(1).all { it == Word.GoOn })
        assertEquals(Word.NothingSaid, words.last())
    }

    @Test fun aClickIsNotSomethingSaid() {
        assertEquals(Word.NothingSaid, words(QUIET to 50, LOUD to 1, QUIET to 149).last())
    }

    @Test fun aFirstWordJustBeforeTheTimeIsUpIsNotCutOff() {
        val words = words(QUIET to 198, LOUD to 20, QUIET to 30)
        assertTrue(words.dropLast(1).all { it == Word.GoOn })
        assertEquals(Word.Pause, words.last())
    }

    private companion object {
        const val QUIET = -60.0
        const val MURMUR = -53.0
        const val LOUD = -20.0
    }
}
