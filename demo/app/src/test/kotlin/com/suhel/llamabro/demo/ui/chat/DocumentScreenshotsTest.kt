package com.suhel.llamabro.demo.ui.chat

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.suhel.llamabro.demo.R
import com.suhel.llamabro.demo.data.AppLayout
import com.suhel.llamabro.demo.data.db.MessageDocument
import com.suhel.llamabro.demo.designsystem.patterns.chat.CodeMarker
import com.suhel.llamabro.demo.designsystem.patterns.chat.LocalCodeMarker
import com.suhel.llamabro.demo.designsystem.patterns.chat.MarkdownText
import com.suhel.llamabro.demo.runtime.DocumentLimits
import com.suhel.llamabro.demo.runtime.Limit
import com.suhel.llamabro.demo.text.asUiText
import com.suhel.llamabro.demo.text.uiPlural
import com.suhel.llamabro.demo.text.uiText
import com.suhel.llamabro.demo.ui.Shots
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.util.concurrent.CountDownLatch

/** A document in the bar and on its message (D225), and a reply's tasks, footnotes and coloured code (D227). */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w360dp-h1600dp-xhdpi")
class DocumentScreenshotsTest : Shots() {
    private val long = "Residential lease agreement for 14 Fern Street, signed copy.pdf"
    private val lease = MessageDocument("a.txt", "Lease agreement.pdf", pages = 12)

    @Composable
    private fun Chat(
        document: DraftDocument?,
        text: String,
        limit: Limit? = null,
        height: Dp = 780.dp,
        recording: Boolean = false,
    ) {
        val data = ChatPreviewData
        val asked =
            listOf(
                data.user(1, 0, "Can I have a cat?").copy(document = labelOf(lease)),
                data.reply(2, 1, "Yes, with a deposit."),
                if (recording) {
                    // a voice message, which the media line is about
                    data.user(3, 2, "").copy(voice = VoiceItem(File("clip.wav"), "0:12", List(LEVELS) { 0.4f }))
                } else {
                    data.user(3, 2, "").copy(document = DocumentLine(long, uiPlural(R.plurals.chat_pages, 167)))
                },
            )
        Box(Modifier.height(height)) {
            ChatContent(
                ChatScreenState(
                    ChatBar(data.header("Qwen3.5 0.8B"), "Lease", waking = false),
                    asked,
                    false,
                    ChatBottom(readOnly = false, problem = null, limit = limit),
                ),
                ChatLive(
                    streaming = { null },
                    draft = { ComposerDraft(text) },
                    composer = {
                        data.composerIdle.copy(
                            text = text,
                            hasAttachment = document != null,
                            reading = limit != null || (document != null && document.document == null),
                        )
                    },
                    thumbnail = { null },
                    library = { true },
                    document = { document },
                ),
                ChatScreenActions(),
                AppLayout.Sidebar,
                AppLayout.Sidebar.messageStyle(),
            )
        }
    }

    private val reading = DraftDocument(DocumentLine(long, uiText(R.string.chat_reading_page, 123, 167)))
    private val ready = DraftDocument(labelOf(lease), lease)

    @Test fun reading() = capture("Chat-Document-Reading") { Chat(reading, "Ask about it") }

    @Test fun readingLargeFont() =
        capture("Chat-Document-Reading-LargeFont", fontScale = 2f) { Chat(reading, "Ask about it", height = 1300.dp) }

    @Test fun tooLongWithoutTheEmbedder() =
        capture("Chat-Document-NeedsEmbedder") {
            Chat(ready, "Ask about it", DocumentLimits.needsEmbedder("BGE Small", "36\u00A0MB".asUiText()))
        }

    @Test fun unreadableMedia() =
        capture("Chat-Document-UnreadableMedia") {
            Chat(ready, "Ask about it", DocumentLimits.unreadableMedia(), recording = true)
        }

    private val text =
        "## Packing\n\n- [x] Passport\n- [ ] Book the train[^train]\n  - [ ] Both ways\n- A plain item\n\n" +
            "It leaves early[^train][^2].\n\n```kotlin\n// Who is coming\nval names = listOf(\"Ada\", \"Lin\")\n" +
            "fun cost(people: Int) = people * 42.5\nval site = \"https://example.com\"\n```\n\n" +
            "```text\nplain = 1\n```\n\n[^train]: From platform **4**, at 6:10.\n[^2]: Times change in winter.\n"

    private fun markdown(name: String, fontScale: Float = 1f) {
        // the colours come from another thread, once for each theme: each is waited for
        val marked = CountDownLatch(2)
        val marker =
            CodeMarker { code, language ->
                CodeMarks.marks(code, language).also { if (language == "kotlin") marked.countDown() }
            }
        val before = { marks: Long -> rule.waitUntil(WAIT_MILLIS) { marked.count <= marks } }
        var themes = 2L
        capture(name, fontScale, act = { before(--themes) }) {
            CompositionLocalProvider(LocalCodeMarker provides marker) {
                MarkdownText(Markdown.parse(text), {}, Modifier.padding(16.dp))
            }
        }
    }

    @Test fun markdown() = markdown("Reply-Notes")

    @Test fun markdownLargeFont() = markdown("Reply-Notes-LargeFont", fontScale = 2f)

    private companion object {
        const val WAIT_MILLIS = 10_000L
    }
}

/** A voice message's bars, as many as a short clip draws. */
private const val LEVELS = 40
