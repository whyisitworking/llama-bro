package com.suhel.llamabro.demo.ui.chat

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SendingTest {
    @Test fun aSendStartedInAScopeThatHasEndedStillRunsAndEnds() =
        runBlocking {
            val discarded = mutableListOf<String>()
            val sending = Sending(inBar = { emptyList() }, discard = { discarded += it })
            var sent = false
            sending.start(CoroutineScope(Job().apply { cancel() }), listOf("p.jpg")) { sent = true }
            assertTrue("the send ran", sent)
            assertEquals("the send ended", listOf("p.jpg"), discarded)
            sending.join()
        }

    @Test fun noSendStartsOnceTheBarIsGone() =
        runBlocking {
            val sending = Sending(inBar = { emptyList() }, discard = {})
            sending.notCarried(listOf("p.jpg"), closing = true)
            var sent = false
            sending.start(this, listOf("p.jpg")) { sent = true }
            assertFalse("its files are being deleted", sent)
            sending.join()
        }
}
