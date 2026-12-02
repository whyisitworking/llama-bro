package com.suhel.llamabro.demo

import android.os.StrictMode
import android.os.strictmode.Violation

/**
 * Every StrictMode guard Android has, for the main thread and for the whole process (D240). Debug builds run under it
 * with a log line and, on the main thread, a flash of the screen; the device tests send each violation to their
 * recorder, which fails the test. Release builds never install it.
 */
internal object StrictGuards {
    /** Installs both policies; with [onViolation], each violation goes to it, on the thread that raised it. */
    fun install(onViolation: ((Violation) -> Unit)? = null) {
        val thread =
            StrictMode.ThreadPolicy
                .Builder()
                .detectAll()
                .penaltyLog()
        val vm =
            StrictMode.VmPolicy
                .Builder()
                .detectAll()
                .penaltyLog()
        if (onViolation == null) {
            thread.penaltyFlashScreen()
        } else {
            thread.penaltyListener(Runnable::run) { onViolation(it) }
            vm.penaltyListener(Runnable::run) { onViolation(it) }
        }
        StrictMode.setThreadPolicy(thread.build())
        StrictMode.setVmPolicy(vm.build())
    }
}
