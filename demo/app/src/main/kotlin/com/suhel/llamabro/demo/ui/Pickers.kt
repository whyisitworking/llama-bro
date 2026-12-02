package com.suhel.llamabro.demo.ui

import android.content.ActivityNotFoundException
import androidx.activity.result.ActivityResultLauncher

/** Opens the system's picker for [input]; on a phone with none, [missing] says so instead of the app closing. */
fun <I> ActivityResultLauncher<I>.launchOr(input: I, missing: () -> Unit) {
    try {
        launch(input)
    } catch (_: ActivityNotFoundException) {
        missing()
    }
}
