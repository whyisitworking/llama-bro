package com.suhel.llamabro.demo.ui.models

import com.suhel.llamabro.DeviceKind
import com.suhel.llamabro.demo.models.Catalog
import com.suhel.llamabro.demo.models.DeviceFacts
import com.suhel.llamabro.demo.models.FitLabel
import com.suhel.llamabro.demo.text.english
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Where the Models page puts each model the phone doesn't have: in one place, whatever the phone. */
class SuggestionsTest {
    private val all = Catalog.suggested.map(ModelEntry::of)
    private val phones =
        listOf(1L, 3L, 4L, 6L, 8L, 12L, 16L).map { gb ->
            DeviceFacts(gb shl 30, DeviceKind.Gpu)
        }

    @Test fun everyModelIsInExactlyOnePlace() {
        for (phone in phones) {
            for (first in listOf(true, false)) {
                for (untaken in listOf(all, all.drop(2), all.take(1))) {
                    val s = suggestionsOf(untaken, phone, first)
                    val placed = listOfNotNull(s.pick) + s.rest + s.tooBig
                    assertEquals("$phone", untaken.map { it.repo }.sorted(), placed.map { it.repo }.sorted())
                    assertTrue("too big ones have their own", s.rest.none { label(it, phone) == FitLabel.TooBig })
                    assertTrue(s.tooBig.all { label(it, phone) == FitLabel.TooBig })
                }
            }
        }
    }

    @Test fun thePickRunsWellElseItIsTheSmallestAndSaysSo() {
        for (phone in phones) {
            val s = suggestionsOf(all, phone, first = true)
            val good = bestFirst(all, phone).firstOrNull { label(it, phone) in GOOD }
            assertEquals(good ?: all.minByOrNull { it.size!!.bytes }, s.pick)
            assertEquals(good == null, s.short)
        }
        assertTrue("a phone with room for nothing is among them", suggestionsOf(all, phones.first(), true).short)
        assertFalse("and one with plenty", suggestionsOf(all, phones.last(), true).short)
    }

    @Test fun aPhoneWithAModelHasNoPickAndAnUnreadOneHasNothing() {
        assertNull(suggestionsOf(all, phones.last(), first = false).pick)
        assertEquals(Suggestions(), suggestionsOf(all, null, first = true))
    }

    @Test fun everyModelSaysWhatItIsBestFor() {
        val purposes = Catalog.suggested.associate { it.realName to it.purpose.english }
        assertEquals(
            mapOf(
                "Qwen3.5 0.8B" to "Quick answers",
                "Llama 3.2 3B" to "Everyday chat",
                "Gemma 3 4B" to "Writing",
                "Qwen3.5 4B" to "Thinks it through",
                "LFM3 Omni 2B" to "Talk out loud",
                "Qwen3.5 9B" to "Deepest answers",
            ),
            purposes,
        )
    }
}
