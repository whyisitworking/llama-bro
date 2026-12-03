package com.suhel.llamabro.devicetest

import android.os.strictmode.Violation

/**
 * Whether a StrictMode violation belongs to code outside the app's APK (D240, D242); every other one is the app's to
 * fix, a library's included. The stack is read innermost first: the frames above our first frame (all of them when
 * there is none) are what ran between our call and the I/O, and the violation is foreign when one of them is code that
 * isn't in the APK: the system server (through Binder), the phone maker's additions to Android (OnePlus's, and the
 * loader that plugs them into Android's own classes), Google's accessibility test framework loading its strings, or
 * StrictMode's own collection before it counts activities. Android's standard APIs that our code calls on the main
 * thread (shared preferences, files) are not on the list: calling them there is ours.
 */
object ForeignCode {
    private const val OURS = "com.suhel.llamabro"
    private val FOREIGN =
        listOf(
            "com.android.server.",
            "com.oplus.",
            "oplus.",
            "system.ext.",
            "com.google.android.apps.common.testing.accessibility.",
            "android.os.StrictMode.decrementExpectedActivityCount",
        )

    /** OnePlus's classes put into Android's own packages, as `android.widget.OplusScrollOptimizationHelper`. */
    private val VENDOR_CLASS = Regex("""\.Oplus\w*\.""")

    /** [frames] as `className.methodName`, innermost first. */
    fun isForeign(frames: List<String>): Boolean =
        frames.takeWhile { !it.startsWith(OURS) }.any { frame ->
            FOREIGN.any { frame.startsWith(it) } || VENDOR_CLASS.containsMatchIn(frame)
        }

    fun isForeign(violation: Violation): Boolean =
        isForeign(violation.stackTrace.map { "${it.className}.${it.methodName}" })
}
