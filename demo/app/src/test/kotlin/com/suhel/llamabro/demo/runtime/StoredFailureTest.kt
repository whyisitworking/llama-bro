package com.suhel.llamabro.demo.runtime

import com.suhel.llamabro.demo.R
import com.suhel.llamabro.demo.text.asUiText
import com.suhel.llamabro.demo.text.english
import com.suhel.llamabro.demo.text.uiText
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test

/** A failed reply's line as the chat database keeps it: a code for a limit, read back in the phone's language (D264). */
class StoredFailureTest {
    @Test fun everyLimitAReplyFailsWithComesBackAsItWas() {
        for (limit in listOf(
            Limits.contextExceeded("Qwen3.5 0.8B"),
            Limits.insufficientMemory("Gemma 3 4B"),
            Limits.modelGone("Qwen3.5 4B"),
        )) {
            val stored = checkNotNull(StoredFailure.encode(limit.line)) { "${limit.line.english} has no code" }
            assertFalse("no English is stored: $stored", limit.line.english in stored)
            assertEquals(limit.line, StoredFailure.decode(stored))
        }
        assertEquals(
            "This chat is longer than Qwen3.5 0.8B can hold.",
            StoredFailure.lineFor(StoredFailure.encode(Limits.contextExceeded("Qwen3.5 0.8B").line)).english,
        )
    }

    @Test fun aNameWithAnyCharactersComesBackWhole() {
        val name = "someone's model: v2 · Q4"
        val line = Limits.modelGone(name).line
        assertEquals(line, StoredFailure.decode(checkNotNull(StoredFailure.encode(line))))
    }

    @Test fun anyOtherLineHasNoCode() {
        assertNull(StoredFailure.encode(Limits.didNotStart("Qwen3.5 0.8B").line))
        assertNull(StoredFailure.encode(uiText(R.string.common_that_did_not_work)))
        assertNull(StoredFailure.encode("This chat is longer than Qwen3.5 0.8B can hold.".asUiText()))
    }

    @Test fun anOlderRowsEnglishShowsAsItWasWritten() {
        val old = "This chat is longer than Qwen3.5 0.8B can hold."
        assertEquals(old.asUiText(), StoredFailure.decode(old))
        assertEquals(old, StoredFailure.lineFor(old).english)
    }

    @Test fun aFailureWithNoLineSaysThatDidNotWork() {
        assertEquals("That didn't work.", StoredFailure.lineFor(null).english)
    }

    @Test fun aCodeThisVersionDoesNotKnowSaysThatDidNotWork() {
        assertEquals("That didn't work.", StoredFailure.decode("\u001Fsome_later_key\u001FQwen").english)
    }
}
