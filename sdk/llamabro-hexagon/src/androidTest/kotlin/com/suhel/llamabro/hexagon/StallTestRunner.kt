package com.suhel.llamabro.hexagon

import android.os.Bundle
import android.system.Os
import androidx.test.runner.AndroidJUnitRunner

/**
 * Sets the NPU backend's test switch (sdk/native/patches/0010) before anything can load the backend, which looks for it
 * once, then. "0" changes nothing; [StallDeviceTest] sets it to "1" for one stall.
 */
class StallTestRunner : AndroidJUnitRunner() {
    override fun onCreate(arguments: Bundle?) {
        Os.setenv(TEST_STALL, "0", true)
        super.onCreate(arguments)
    }
}

internal const val TEST_STALL = "GGML_HEXAGON_TEST_STALL"
