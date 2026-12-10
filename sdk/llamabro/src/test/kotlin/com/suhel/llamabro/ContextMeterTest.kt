package com.suhel.llamabro

import com.suhel.llamabro.chat.Timings
import com.suhel.llamabro.conversation.ContextMeter
import com.suhel.llamabro.conversation.ContextUsage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ContextMeterTest {
    private fun timings(prompt: Int, cached: Int, predicted: Int) =
        Timings(prompt, cached, 0.0, predicted, 0.0, null, null)

    @Test
    fun aCompactionLeavesTheSizeUnknownUntilTheNextRequestMeasuresIt() {
        val meter = ContextMeter(8192)
        // nothing measured yet: a restored conversation, say
        assertNull(meter.tokens)
        assertEquals(ContextUsage(0, 8192), meter.usage.value)

        meter.measured(timings(prompt = 100, cached = 6000, predicted = 40))
        assertEquals(6140, meter.tokens)
        assertEquals(ContextUsage(6140, 8192), meter.usage.value)

        // what the app shows keeps its value; the conversation no longer acts on it
        meter.compacted()
        assertNull(meter.tokens)
        assertEquals(ContextUsage(6140, 8192), meter.usage.value)

        meter.measured(timings(prompt = 900, cached = 0, predicted = 5))
        assertEquals(905, meter.tokens)
    }
}
