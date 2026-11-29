package com.suhel.llamabro.hub.internal

import com.suhel.llamabro.DownloadPhase
import com.suhel.llamabro.DownloadProgress
import com.suhel.llamabro.hub.DownloadState
import com.suhel.llamabro.hub.HfModel
import com.suhel.llamabro.hub.PlanOptions
import com.suhel.llamabro.hub.spi.Response
import com.suhel.llamabro.hub.spi.Transport
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.file.Files

class DownloadStatesTest {
    private fun downloading() =
        DownloadState.Downloading(DownloadProgress(DownloadPhase.Downloading, 1, 2, null, 0, 1, null, null))

    private val noTransport =
        object : Transport {
            override suspend fun open(
                method: String,
                url: String,
                headers: Map<String, String>,
                range: Long?,
                rangeEnd: Long?,
            ): Response = error("the settle reads the disk only")
        }

    private fun states(afterSettleRead: () -> Unit): DownloadStates {
        val cache = Files.createTempDirectory("download-states-").toFile()
        val layout = CacheLayout(cache)
        val plans = PlanStore(layout, JvmStorage())
        val lookup = CacheLookup(layout)
        val planner = Planner("http://127.0.0.1:1", layout, JvmStorage(), lookup, plans, noTransport)
        return DownloadStates(plans, LocalCopies(layout, JvmStorage()), lookup, planner, null, afterSettleRead)
    }

    @Test fun settleLeavesAnEqualDownloadingWrittenAfterItsRead() =
        runBlocking {
            val model = HfModel("test/choice:Q8_0")
            val options = PlanOptions()
            lateinit var states: DownloadStates
            lateinit var key: String
            // between the settle's read of the state and its swap, an equal Downloading is written again
            states = states { states.set(key, downloading()) }
            key = states.key(model, options)
            val flow = states.track(key, model, options)
            states.awaitLoaded(model, options)
            states.set(key, downloading())
            states.settleIdle(key, model, options)!!.join()
            assertTrue("the disk overwrote a newer Downloading: ${flow.value}", flow.value is DownloadState.Downloading)
        }

    @Test fun settleSwapsWhenNothingWroteSinceItsRead() =
        runBlocking {
            val model = HfModel("test/choice:Q8_0")
            val options = PlanOptions()
            val states = states {}
            val key = states.key(model, options)
            val flow = states.track(key, model, options)
            states.awaitLoaded(model, options)
            states.set(key, downloading())
            states.settleIdle(key, model, options)!!.join()
            assertEquals(DownloadState.Absent, flow.value)
        }
}
