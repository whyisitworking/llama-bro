package com.suhel.llamabro.demo.designsystem.samples

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.unit.dp
import com.suhel.llamabro.demo.designsystem.components.TextAction
import com.suhel.llamabro.demo.designsystem.effects.TypingDots
import com.suhel.llamabro.demo.designsystem.foundation.DemoTheme
import com.suhel.llamabro.demo.designsystem.patterns.chat.ChipRows
import com.suhel.llamabro.demo.designsystem.patterns.chat.CodeBlock
import com.suhel.llamabro.demo.designsystem.patterns.chat.DayLabel
import com.suhel.llamabro.demo.designsystem.patterns.chat.HeldNote
import com.suhel.llamabro.demo.designsystem.patterns.chat.JumpToLatest
import com.suhel.llamabro.demo.designsystem.patterns.chat.LimitLine
import com.suhel.llamabro.demo.designsystem.patterns.chat.MarkdownAlignment
import com.suhel.llamabro.demo.designsystem.patterns.chat.MarkdownBlock
import com.suhel.llamabro.demo.designsystem.patterns.chat.MarkdownBlocks
import com.suhel.llamabro.demo.designsystem.patterns.chat.MarkdownSpan
import com.suhel.llamabro.demo.designsystem.patterns.chat.MarkdownText
import com.suhel.llamabro.demo.designsystem.patterns.chat.ModelBubble
import com.suhel.llamabro.demo.designsystem.patterns.chat.OpenReply
import com.suhel.llamabro.demo.designsystem.patterns.chat.StarterChips
import com.suhel.llamabro.demo.designsystem.patterns.chat.SwitchDivider
import com.suhel.llamabro.demo.designsystem.patterns.chat.ThoughtFold
import com.suhel.llamabro.demo.designsystem.patterns.chat.ThoughtState
import com.suhel.llamabro.demo.designsystem.patterns.chat.UserBubble
import com.suhel.llamabro.demo.designsystem.patterns.chat.VoiceClip
import com.suhel.llamabro.demo.designsystem.patterns.models.DownloadRow
import com.suhel.llamabro.demo.designsystem.patterns.models.DownloadStage
import com.suhel.llamabro.demo.designsystem.patterns.models.DownloadView

private fun p(vararg spans: MarkdownSpan) = MarkdownBlock.Paragraph(spans.toList())

private fun t(text: String) = MarkdownSpan(text)

internal val BioReply =
    MarkdownBlocks(
        listOf(
            p(t("Here's a warm, concise version you can tweak:")),
            p(
                MarkdownSpan(
                    "\"I'm a designer who turns messy problems into calm, simple products. Lately I've been…\"",
                    italic = true,
                ),
            ),
        ),
    )

internal val KotlinReply =
    MarkdownBlocks(
        listOf(
            MarkdownBlock.Heading(1, listOf(t("Lists in Kotlin"))),
            MarkdownBlock.Heading(2, listOf(t("Reversing a list"))),
            p(
                t("Use "),
                MarkdownSpan("asReversed()", code = true),
                t(" for a "),
                MarkdownSpan("view", bold = true),
                t(", or "),
                MarkdownSpan("reversed()", code = true),
                t(" for a copy:"),
            ),
            MarkdownBlock.Code(
                "kotlin",
                "val numbers = listOf(1, 2, 3)\nval view = numbers.asReversed()\nval copy = numbers.reversed()",
            ),
            MarkdownBlock.ListItem(
                ordered = true,
                index = 1,
                spans = listOf(t("A view follows later changes to the list.")),
                blocks =
                    listOf(
                        MarkdownBlock.ListItem(ordered = false, index = 0, spans = listOf(t("Writes show through."))),
                    ),
            ),
            MarkdownBlock.ListItem(ordered = true, index = 2, spans = listOf(t("A copy doesn't."))),
            MarkdownBlock.Heading(3, listOf(t("What each costs"))),
            MarkdownBlock.Table(
                alignments = listOf(MarkdownAlignment.Start, MarkdownAlignment.End),
                header = listOf(listOf(t("Call")), listOf(t("Cost"))),
                rows =
                    listOf(
                        listOf(listOf(MarkdownSpan("asReversed()", code = true)), listOf(t("O(1)"))),
                        listOf(listOf(MarkdownSpan("reversed()", code = true)), listOf(t("O(n)"))),
                        listOf(listOf(MarkdownSpan("toList()", code = true)), listOf(t("O(n)"))),
                    ),
            ),
            MarkdownBlock.Quote(listOf(p(t("Prefer the view unless you need a snapshot.")))),
            MarkdownBlock.Rule,
            p(
                t("More in the "),
                MarkdownSpan("Kotlin docs", link = "https://kotlinlang.org/docs/collection-ordering.html"),
                t("."),
            ),
        ),
    )

/**
 * The sidebar layout's open page: a held message, the wake hairline, a folded thought, a reply with its speed, and the
 * thinking opened.
 */
@Composable
internal fun ChatOpenSamples() {
    SampleFrame {
        UserBubble("Help me write a short bio for my portfolio")
        HeldNote("Qwen3.5 0.8B will answer the moment it's here")
        StillHairline()
        Column(verticalArrangement = Arrangement.spacedBy(0.dp)) {
            ThoughtFold(ThoughtState(seconds = 4, expanded = false, text = ""), onToggle = {})
            OpenReply(content = { MarkdownText(BioReply, onCopyCode = {}) })
        }
        UserBubble("What's this plant? Is it healthy?", images = listOf(rememberSamplePhoto()))
        UserBubble("", voice = VoiceClip(SampleLevels, "0:42"))
        TypingDots()
        ThoughtFold(
            ThoughtState(
                seconds = null,
                expanded = true,
                text =
                    "Broad, glossy leaves with a split pattern, likely a monstera. Brown patches near the " +
                        "edges could mean too much sun or dry air…",
            ),
            onToggle = {},
        )
        SwitchDivider("Switched to Deep")
        StarterChips(listOf("Plan my week", "Explain like I'm 12", "Draft a reply"), onPick = {})
        ChipRows(listOf("qwen", "gemma 3", "phi", "Qwen", "Gemma", "Llama", "SmolLM", "Coder"), onPick = {})
        LimitLine("Gemma 3 4B can't see images.", action = TextAction("Switch model") {})
        LimitLine("This chat outgrew Qwen3.5 0.8B's memory.", action = TextAction("New chat") {})
        LimitLine(
            "Gemma 3 4B needs more memory than this phone has free right now.",
            action = TextAction("Try again") {},
            secondAction = TextAction("Smaller size") {},
        )
        LimitLine("This document is too long to send whole. BGE Small will search it.") {
            DownloadRow(
                "BGE Small",
                DownloadView(DownloadStage.Downloading, "Q8_0", 0.33f, "12 of 36 MB · 4 s left"),
                onToggle = {},
                onCancel = {},
            )
        }
        JumpToLatest(visible = true, onClick = {})
    }
}

/** The chat list layout's bubbles with times and a day label, markdown and code. */
@Composable
internal fun ChatBubbleSamples() {
    SampleFrame {
        DayLabel("Today")
        UserBubble("Make my bio shorter and warmer", time = "9:37")
        ModelBubble(
            content = {
                Column {
                    ThoughtFold(ThoughtState(seconds = 2, expanded = false, text = ""), onToggle = {})
                    MarkdownText(
                        MarkdownBlocks(
                            listOf(
                                p(t("Here's a tighter version that leads with what you make, not your titles:")),
                                p(t("\"I design calm tools for busy people…\"")),
                            ),
                        ),
                        onCopyCode = {},
                    )
                }
            },
            time = "9:38",
        )
        UserBubble("How do I reverse a list in Kotlin?", time = "9:39")
        UserBubble("", time = "9:40", voice = VoiceClip(SampleLevels, "0:42", playing = true, progress = 0.4f))
        ModelBubble(content = { MarkdownText(KotlinReply, onCopyCode = {}) }, time = "9:39")
        CodeBlock("adb shell am start -n com.suhel.llamabro.demo/.MainActivity", onCopy = {})
    }
}

@Composable
internal fun rememberSamplePhoto(): ImageBitmap =
    remember {
        ImageBitmap(336, 252).also { bitmap ->
            val canvas = Canvas(bitmap)
            val paint =
                Paint().apply {
                    shader =
                        Brush
                            .linearGradient(
                                listOf(Color(0xFF9CC7A0), Color(0xFF5F9A68), Color(0xFF3F6E48)),
                                start = Offset(0f, 0f),
                                end = Offset(336f, 252f),
                            ).let {
                                (it as ShaderBrush).createShader(
                                    androidx.compose.ui.geometry
                                        .Size(336f, 252f),
                                )
                            }
                }
            canvas.drawRect(Rect(0f, 0f, 336f, 252f), paint)
        }
    }

@LightDarkPreviews
@Composable
private fun ChatOpenPreview() = DemoTheme { ChatOpenSamples() }

@LightDarkPreviews
@Composable
private fun ChatBubblePreview() = DemoTheme { ChatBubbleSamples() }
