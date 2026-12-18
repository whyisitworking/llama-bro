package com.suhel.llamabro.devicetest

import android.os.strictmode.LeakedClosableViolation
import android.os.strictmode.Violation

/**
 * Whether a StrictMode violation belongs to code outside the app's APK (D240, D242); every other one is the app's to
 * fix, a library's included. The stack is read innermost first: the frames above our first frame (all of them when
 * there is none) are what ran between our call and the I/O, and the violation is foreign when one of them is code that
 * isn't in the APK: the system server (through Binder), the phone maker's additions to Android (OnePlus's, and the
 * loader that plugs them into Android's own classes), Google's accessibility test framework loading its strings, or
 * StrictMode's own collection before it counts activities. Android's standard APIs that our code calls on the main
 * thread (shared preferences, files) are not on the list: calling them there is ours.
 *
 * A leaked closeable is reported from its finalizer, with only the name of the code that opened it (its callsite), not
 * a stack. One that Android's own code opened, with no frame of ours anywhere in the report, is the system's: the
 * window insets' surface handles, which the app never holds (F243, D287).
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

    /** Callsites of closeables only Android's own code opens and releases. */
    private val FOREIGN_CALLSITES = setOf("InsetsSourceControl")
    private const val CALLSITE = "Callsite: "

    /** OnePlus's classes put into Android's own packages, as `android.widget.OplusScrollOptimizationHelper`. */
    private val VENDOR_CLASS = Regex("""\.Oplus\w*\.""")

    /** [frames] as `className.methodName`, innermost first; [callsite], a leaked closeable's, when there is one. */
    fun isForeign(
        frames: List<String>,
        callsite: String? = null,
    ): Boolean =
        (callsite in FOREIGN_CALLSITES && frames.none { it.startsWith(OURS) }) ||
            frames.takeWhile { !it.startsWith(OURS) }.any { frame ->
                FOREIGN.any { frame.startsWith(it) } || VENDOR_CLASS.containsMatchIn(frame)
            }

    fun isForeign(violation: Violation): Boolean =
        isForeign(
            violation.stackTrace.map { "${it.className}.${it.methodName}" },
            (violation as? LeakedClosableViolation)?.message?.substringAfter(CALLSITE, "")?.trim()?.ifEmpty { null },
        )
}
