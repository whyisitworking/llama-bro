package com.suhel.llamabro.demo.benchmark

import androidx.benchmark.macro.MacrobenchmarkScope
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import kotlin.concurrent.thread

/**
 * The Java heap the app holds, read from `dumpsys meminfo`. Macrobenchmark's own heap metric is the size of the heap
 * ART has set aside, and the collector sets aside several times what is live (it climbs by 30 to 50 MB during a
 * stream and falls back after a collection); the budget is on what the app holds, the "Heap Alloc" column.
 *
 * Each run's peak is kept for information. The budget reads the heap after each run, once the app has collected its
 * garbage: a peak includes garbage the collector has not reached yet, and on the phone that varied from 30 to 124 MB
 * over the same work while the app kept about 29 MB (F247, D286).
 */
object HeapSampler {
    private const val OUTPUT_FILE = "heap-alloc.json"
    private const val POLL_MILLIS = 500L

    // the app's HeapCollector (the app's benchmark source set), which this module can't depend on
    private const val COLLECT_ACTION = "com.suhel.llamabro.demo.benchmark.COLLECT"
    private const val COLLECTED = "result=-1" // Activity.RESULT_OK, as `am broadcast` prints it

    // the row's numbers: Pss, Private Dirty, Private Clean, SwapPss, Rss, Heap Size, Heap Alloc, Heap Free
    private const val ALLOC_COLUMN = 6

    private val peaksKb = mutableListOf<Long>()
    private val keptKb = mutableListOf<Long>()

    /**
     * Runs [block] while sampling; keeps the highest Heap Alloc seen during it as one run's peak, then the Heap Alloc
     * after the app has collected as what it kept.
     */
    fun MacrobenchmarkScope.sampling(block: () -> Unit) {
        var peak = 0L
        val sampler =
            thread {
                try {
                    while (true) {
                        peak = maxOf(peak, heapAllocKb())
                        Thread.sleep(POLL_MILLIS)
                    }
                } catch (_: InterruptedException) {
                    // the block is over
                }
            }
        try {
            block()
        } finally {
            sampler.interrupt()
            sampler.join()
        }
        peaksKb += peak
        keptKb += keptHeapKb()
        save()
    }

    private fun MacrobenchmarkScope.keptHeapKb(): Long {
        val answer = device.executeShellCommand("am broadcast -a $COLLECT_ACTION -p $packageName")
        check(COLLECTED in answer) { "the app did not collect: ${answer.trim()}" }
        return heapAllocKb()
    }

    private fun MacrobenchmarkScope.heapAllocKb(): Long {
        val row =
            device
                .executeShellCommand("dumpsys meminfo $packageName")
                .lineSequence()
                .firstOrNull { it.trimStart().startsWith("Dalvik Heap") }
                ?: return 0
        val numbers =
            row
                .trim()
                .removePrefix("Dalvik Heap")
                .trim()
                .split(Regex("\\s+"))
                .mapNotNull { it.toLongOrNull() }
        return numbers.getOrElse(ALLOC_COLUMN) { 0 }
    }

    /** Beside the benchmark's own results, where the build collects them from the phone. */
    private fun save() {
        val dir = InstrumentationRegistry.getArguments().getString("additionalTestOutputDir") ?: return
        val peaks = peaksKb.joinToString(prefix = "[", postfix = "]")
        val kept = keptKb.joinToString(prefix = "[", postfix = "]")
        File(dir, OUTPUT_FILE).writeText("""{"javaHeapAllocatedPeakKb": $peaks, "javaHeapKeptKb": $kept}""")
    }
}
