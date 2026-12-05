package com.suhel.llamabro.demo.lint

import com.android.tools.lint.checks.infrastructure.TestFiles.kotlin
import com.android.tools.lint.checks.infrastructure.TestLintTask.lint
import org.junit.Test

class HardcodedTextDetectorTest {
    private val stubs =
        arrayOf(
            kotlin(
                """
                package com.suhel.llamabro.demo.text
                annotation class Untranslated(val reason: String)
                """,
            ).indented(),
            kotlin(
                """
                package android.util
                object Log { fun d(tag: String, msg: String) = 0 }
                """,
            ).indented(),
        )

    private fun check(path: String, source: String) =
        lint()
            .files(*stubs, kotlin(path, source.trimIndent()))
            .issues(HardcodedTextDetector.ISSUE)
            .allowMissingSdk()

    @Test fun wordsOnAScreenAreReported() {
        check(
            "src/main/kotlin/com/suhel/llamabro/demo/ui/Screen.kt",
            """
            package com.suhel.llamabro.demo.ui
            fun label() = "Try again"
            fun title() = "Settings"
            fun line(name: String) = "${'$'}name can't see images."
            """,
        ).run().expectErrorCount(3).expectContains("DemoHardcodedText")
    }

    @Test fun wordsBelowTheScreensAreReportedToo() {
        check(
            "src/main/kotlin/com/suhel/llamabro/demo/runtime/Limits.kt",
            """
            package com.suhel.llamabro.demo.runtime
            fun line() = "The connection dropped."
            """,
        ).run().expectErrorCount(1)
    }

    @Test fun textNobodyReadsIsNot() {
        check(
            "src/main/kotlin/com/suhel/llamabro/demo/ui/Screen.kt",
            """
            package com.suhel.llamabro.demo.ui
            import android.util.Log
            const val TAG = "LlamaBroChat"
            fun keys() = listOf("chat_id", "image/png", "q4_k_m", "%1${'$'}s")
            fun f(x: Int) {
                Log.d(TAG, "load took too long")
                require(x > 0) { "a count is positive" }
                check(x < 9) { "Too many" }
                if (x == 3) throw IllegalStateException("No model here")
            }
            @Suppress("Some Rule")
            fun g() = Regex("Title: (.*)")
            """,
        ).run().expectClean()
    }

    @Test fun aConstantThatReadsAsWordsIsReported() {
        check(
            "src/main/kotlin/com/suhel/llamabro/demo/chat/Titles.kt",
            """
            package com.suhel.llamabro.demo.chat
            const val NEW_CHAT_TITLE = "New chat"
            """,
        ).run().expectErrorCount(1)
    }

    @Test fun anUntranslatedDeclarationIsNot() {
        check(
            "src/main/kotlin/com/suhel/llamabro/demo/chat/ChatTitles.kt",
            """
            package com.suhel.llamabro.demo.chat
            import com.suhel.llamabro.demo.text.Untranslated
            @Untranslated("the model reads it: upstream's prompt, word for word")
            fun prompt(q: String) = "Based on the following interaction, generate a title. ${'$'}q"
            """,
        ).run().expectClean()
    }

    @Test fun anUntranslatedPropertyIsNot() {
        check(
            "src/main/kotlin/com/suhel/llamabro/demo/chat/Markers.kt",
            """
            package com.suhel.llamabro.demo.chat
            import com.suhel.llamabro.demo.text.Untranslated
            @Untranslated("a stored marker the database matches")
            const val NEW_CHAT_TITLE = "New chat"
            @Untranslated("searched for as written")
            internal val searches = listOf("Qwen", "Gemma")
            object History {
                @Untranslated("the model reads it")
                const val VOICE_REPLY = "Reply to this voice message."
            }
            """,
        ).run().expectClean()
    }

    @Test fun previewsTestsAndTheGalleryAreNot() {
        check(
            "src/main/kotlin/com/suhel/llamabro/demo/ui/ChatPreviews.kt",
            """
            package com.suhel.llamabro.demo.ui
            val sample = "What about tomorrow?"
            """,
        ).run().expectClean()
        check(
            "src/main/kotlin/com/suhel/llamabro/demo/designsystem/samples/ChatSamples.kt",
            """
            package com.suhel.llamabro.demo.designsystem.samples
            val sample = "What about tomorrow?"
            """,
        ).run().expectClean()
        check(
            "src/test/kotlin/com/suhel/llamabro/demo/ui/ScreenTest.kt",
            """
            package com.suhel.llamabro.demo.ui
            val expected = "Try again"
            """,
        ).run().expectClean()
    }
}
