package com.suhel.llamabro.demo.ui.chat

import com.suhel.llamabro.demo.chat.ChatModelState
import com.suhel.llamabro.demo.models.DownloadStatus
import com.suhel.llamabro.demo.models.Format
import com.suhel.llamabro.demo.text.english
import com.suhel.llamabro.demo.text.englishOrNull
import org.junit.Assert.assertEquals
import org.junit.Test

/** The top bar's download label says what the download's row says. */
class ChatHeaderTest {
    private fun header(etaSeconds: Long?): ChatHeader =
        ChatHeader.of(
            "Qwen3.5 0.8B",
            ChatModelState.Downloading(DownloadStatus.Downloading(42, 100, 1_000, etaSeconds)),
        )

    @Test fun theTimeLeftRoundsAsTheRowsDoes() {
        // 61 s rounds to 1 min to the nearest minute, and up to 2 on the row
        assertEquals(Format.timeLeftAbout(61).english, header(61).timeLeft.englishOrNull)
        assertEquals(Format.timeLeftAbout(20).english, header(20).timeLeft.englishOrNull)
    }

    @Test fun theShareIsWholePercentAndNoTimeLeftIsNone() {
        assertEquals("42%", header(null).share)
        assertEquals(null, header(null).timeLeft)
    }
}
