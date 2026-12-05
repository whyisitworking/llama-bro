package com.suhel.llamabro.demo.runtime

import com.suhel.llamabro.demo.letAWrongActionLand
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Test
import java.util.Collections

class OrderedWritesTest {
    // as on the app's scope, a failed write is logged, not thrown at the thread
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default + CoroutineExceptionHandler { _, _ -> })

    @After fun tearDown() = scope.cancel()

    @Test fun aWriteWaitsForTheOneAskedForBeforeIt() =
        runBlocking {
            val writes = OrderedWrites(scope)
            val done = Collections.synchronizedList(mutableListOf<String>())
            val gate = CompletableDeferred<Unit>()
            writes.launch {
                gate.await()
                done += "first"
            }
            val second = writes.launch { done += "second" }
            // the second doesn't run while the first waits
            letAWrongActionLand()
            assertEquals(emptyList<String>(), done.toList())
            gate.complete(Unit)
            withTimeout(10_000) { second.join() }
            assertEquals(listOf("first", "second"), done.toList())
        }

    @Test fun aFailedWriteDoesNotStopTheNext() =
        runBlocking {
            val writes = OrderedWrites(scope)
            writes.launch { error("the disk is full") }
            var ran = false
            withTimeout(10_000) { writes.launch { ran = true }.join() }
            assertEquals(true, ran)
        }

    @Test fun manyQuickWritesLandInOrder() =
        runBlocking {
            val writes = OrderedWrites(scope)
            val done = Collections.synchronizedList(mutableListOf<Int>())
            val jobs = (0 until 200).map { i -> writes.launch { done += i } }
            withTimeout(10_000) { jobs.forEach { it.join() } }
            assertEquals((0 until 200).toList(), done.toList())
        }
}
