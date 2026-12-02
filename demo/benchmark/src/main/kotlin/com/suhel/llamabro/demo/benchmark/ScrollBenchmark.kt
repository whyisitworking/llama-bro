package com.suhel.llamabro.demo.benchmark

import androidx.benchmark.macro.FrameTimingMetric
import androidx.benchmark.macro.junit4.MacrobenchmarkRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.BeforeClass
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** Flinging the Chat list (300 chats) and a chat of 300 messages with code blocks. */
@RunWith(AndroidJUnit4::class)
class ScrollBenchmark {
    @get:Rule val rule = MacrobenchmarkRule()

    @Test fun flingTheChatList() =
        rule.measureWarm(
            metrics = listOf(FrameTimingMetric()),
        ) {
            flingBothWays("chat_list")
        }

    @Test fun flingAChatOf300Messages() =
        rule.measureWarm(
            metrics = listOf(FrameTimingMetric()),
            ready = { openBigChat() },
        ) {
            flingBothWays("message_list")
        }

    companion object {
        @JvmStatic @BeforeClass
        fun seed() = seedTheApp()
    }
}
