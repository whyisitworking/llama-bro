package com.suhel.llamabro.demo.server

import com.suhel.llamabro.server.ServerEvent
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

/** Server mode's log: the requests under way, for the Server page's "N of M busy" (docs/design/server.md §3). */
@OptIn(ExperimentalCoroutinesApi::class)
class ServerLogTest {
    private val log = ServerLog { 0L }

    private fun start(id: Long) =
        log.record(ServerEvent.RequestStarted(id, "192.168.1.12", "POST", "/v1/messages", null))

    private fun end(id: Long) = log.record(ServerEvent.RequestEnded(id, 200, 1_000, 10, 20))

    @Test fun busyCountRisesAndFallsWithRequests() {
        assertEquals(0, log.busy.value)
        start(1)
        start(2)
        assertEquals(2, log.busy.value)
        // a refusal never reached the model: it takes no slot
        log.record(ServerEvent.Rejected("192.168.1.31", "/v1/models", 401, "no key"))
        assertEquals(2, log.busy.value)
        end(1)
        assertEquals(1, log.busy.value)
        // an end whose start was dropped changes nothing
        end(7)
        assertEquals(1, log.busy.value)
        end(2)
        assertEquals(0, log.busy.value)
    }

    @Test fun aRequestCountsFromItsStartAndItsSpeedOutlastsItsLine() {
        assertEquals(RequestLog(), log.log.value)
        start(1)
        assertEquals(RequestLog(asked = true), log.log.value)
        end(1)
        assertEquals(20.0, log.log.value.tokensPerSecond)
        repeat(201) { log.record(ServerEvent.Rejected("192.168.1.31", "/v1/models", 401, "no key")) }
        assertEquals(
            setOf(401),
            log.log.value.lines
                .map { it.status }
                .toSet(),
        )
        assertEquals(20.0, log.log.value.tokensPerSecond)
        // serving again goes on with the same log, so they stay with its lines
        log.forgetOpen()
        assertEquals(200, log.log.value.lines.size)
        assertEquals(20.0, log.log.value.tokensPerSecond)
    }

    @Test fun aRequestUnderWayHasAlwaysBeenAsked() =
        runTest(UnconfinedTestDispatcher()) {
            val seen = mutableListOf<Pair<Int, Boolean>>()
            // unconfined: it reads the log at the moment the count changes
            val reader = launch { log.busy.collect { seen += it to log.log.value.asked } }
            start(1)
            reader.cancel()
            assertEquals(listOf(0 to false, 1 to true), seen)
        }

    @Test fun aStoppedServerHasNothingBusy() {
        start(1)
        log.forgetOpen()
        assertEquals(0, log.busy.value)
    }
}
