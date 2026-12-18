package com.suhel.llamabro.demo.benchmark

import android.app.Activity
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import androidx.core.content.ContextCompat

/**
 * Collects the app's garbage when the benchmark asks, so the heap it reads next is what the app keeps (D286). A peak
 * read during a stream includes garbage the collector has not reached yet, which on the phone came to 90 to 124 MB
 * against about 29 MB kept (F247). The benchmark runs `am broadcast -a ACTION -p <package>` and waits for the answer.
 */
object HeapCollector {
    const val ACTION = "com.suhel.llamabro.demo.benchmark.COLLECT"

    fun register(app: Context) {
        ContextCompat.registerReceiver(
            app,
            object : BroadcastReceiver() {
                override fun onReceive(context: Context, intent: Intent) {
                    // twice, around the finalizers: objects a finalizer releases are collected by the second pass
                    Runtime.getRuntime().gc()
                    System.runFinalization()
                    Runtime.getRuntime().gc()
                    resultCode = Activity.RESULT_OK
                }
            },
            IntentFilter(ACTION),
            ContextCompat.RECEIVER_EXPORTED,
        )
    }
}
