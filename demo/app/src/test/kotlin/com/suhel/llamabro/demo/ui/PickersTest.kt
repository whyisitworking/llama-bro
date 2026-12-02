package com.suhel.llamabro.demo.ui

import android.content.ActivityNotFoundException
import androidx.activity.result.ActivityResultLauncher
import androidx.activity.result.contract.ActivityResultContract
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.app.ActivityOptionsCompat
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith

/** A picker that isn't on the phone is said to be missing; the app never closes over it. */
@RunWith(AndroidJUnit4::class)
class PickersTest {
    private class Launcher(private val opens: Boolean) : ActivityResultLauncher<Array<String>>() {
        val launched = mutableListOf<Array<String>>()
        override val contract: ActivityResultContract<Array<String>, *> = ActivityResultContracts.OpenDocument()

        override fun launch(input: Array<String>, options: ActivityOptionsCompat?) {
            if (!opens) throw ActivityNotFoundException("no picker")
            launched += input
        }

        override fun unregister() = Unit
    }

    @Test fun aPickerThatOpensIsLaunched() {
        val launcher = Launcher(opens = true)
        var missing = 0
        launcher.launchOr(arrayOf("text/plain")) { missing++ }
        assertEquals(listOf("text/plain"), launcher.launched.map { it.single() })
        assertEquals(0, missing)
    }

    @Test fun noPickerIsSaidToBeMissing() {
        var missing = 0
        Launcher(opens = false).launchOr(arrayOf("text/plain")) { missing++ }
        assertEquals(1, missing)
    }
}
