package com.suhel.llamabro.demo.designsystem.samples

import android.content.res.Configuration
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.tooling.preview.Preview
import com.suhel.llamabro.demo.designsystem.components.DemoIcons
import com.suhel.llamabro.demo.designsystem.components.DividerInset
import com.suhel.llamabro.demo.designsystem.components.GroupedList
import com.suhel.llamabro.demo.designsystem.components.RowQuestion
import com.suhel.llamabro.demo.designsystem.components.SheetFrame
import com.suhel.llamabro.demo.designsystem.components.TextAction
import com.suhel.llamabro.demo.designsystem.foundation.DemoTheme
import com.suhel.llamabro.demo.designsystem.foundation.DemoType
import com.suhel.llamabro.demo.designsystem.foundation.LocalDemoColors
import com.suhel.llamabro.demo.designsystem.patterns.chat.MarkdownBlock
import com.suhel.llamabro.demo.designsystem.patterns.chat.MarkdownBlocks
import com.suhel.llamabro.demo.designsystem.patterns.chat.MarkdownSpan
import com.suhel.llamabro.demo.designsystem.patterns.chat.MarkdownText
import com.suhel.llamabro.demo.designsystem.patterns.models.DownloadPanel
import com.suhel.llamabro.demo.designsystem.patterns.models.DownloadRow
import com.suhel.llamabro.demo.designsystem.patterns.models.DownloadStage
import com.suhel.llamabro.demo.designsystem.patterns.models.DownloadView
import com.suhel.llamabro.demo.designsystem.patterns.models.FitLevel
import com.suhel.llamabro.demo.designsystem.patterns.models.FitSymbol
import com.suhel.llamabro.demo.designsystem.patterns.models.ModelRow
import com.suhel.llamabro.demo.designsystem.patterns.models.QuantHeader
import com.suhel.llamabro.demo.designsystem.patterns.models.QuantRow

private val stages =
    listOf(
        DownloadView(DownloadStage.Downloading, "Q4_K_M", 0.27f, "0.9 of 3.4 GB · 4 min left"),
        DownloadView(DownloadStage.Paused, "Q4_K_M", 0.27f, "0.9 of 3.4 GB"),
        DownloadView(DownloadStage.Waiting, "Q4_K_M", 0f, "after Gemma 3 4B"),
        DownloadView(DownloadStage.Stopped, "UD-Q4_K_XL", 0.27f, "The connection dropped · 0.9 of 3.4 GB kept"),
    )

/** The download panel in each stage, at the card foot's size and a row's footer's, then Downloads' rows, one asking. */
@Composable
internal fun DownloadPanelSamples() {
    SampleFrame {
        for (view in stages) DownloadPanel(view, onToggle = {}, onCancel = {})
        for (view in stages) DownloadPanel(view, onToggle = {}, onCancel = {}, compact = true)
        GroupedList(dividerInset = DividerInset.Ring) {
            for (view in stages) row { DownloadRow("Llama 3.2 3B", view, onToggle = {}, onCancel = {}) }
            row {
                DownloadRow(
                    "Llama 3.2 3B",
                    stages.last(),
                    onToggle = {},
                    onCancel = {},
                    question =
                        RowQuestion(
                            "Remove this download?",
                            TextAction("Remove") {},
                            onCancel = {},
                            detail = "Llama 3.2 3B: the part that has arrived will be deleted.",
                        ),
                )
            }
        }
    }
}

/**
 * The one model row (D123): a Hugging Face result, a suggestion before its fit is known, the default model on the
 * phone, a model that can't chat, a row in each download stage with its compact panel, and a model's page whose link
 * the app takes (a linked model opens in the card's sheet, D156).
 */
@Composable
internal fun ModelRowSamples() {
    val capabilities = listOf(DemoIcons.CapabilityThinks to "Thinks", DemoIcons.CapabilityImages to "Sees images")
    SampleFrame {
        GroupedList {
            row {
                ModelRow(
                    "Gemma 3 4B",
                    FitLevel.Well,
                    "Runs well",
                    maker = "Google",
                    size = "3.4 GB",
                    state = null,
                    capabilities = capabilities,
                    // a Hugging Face result: its download count is line 2's quiet last item
                    downloads = "1.2M",
                    onClick = {},
                )
            }
            row {
                ModelRow(
                    "Qwen3.5 4B",
                    null,
                    "",
                    maker = "Qwen",
                    size = "about 2.7 GB",
                    state = null,
                    capabilities = capabilities,
                    downloads = null,
                )
            }
            row {
                ModelRow(
                    "Qwen3.5 0.8B",
                    FitLevel.Great,
                    "Runs great",
                    maker = "Qwen",
                    size = "0.6 GB",
                    state = "Default",
                    capabilities = listOf(DemoIcons.CapabilityThinks to "Thinks"),
                    downloads = null,
                )
            }
            row {
                ModelRow(
                    "Qwen3-Embedding 0.6B",
                    FitLevel.CantChat,
                    "Can't chat",
                    maker = "Qwen",
                    size = "0.6 GB",
                    state = null,
                    // a model that can't chat: its symbol says so; the name stays in the ink and no embeddings glyph
                    // repeats it
                    capabilities = emptyList(),
                    downloads = null,
                )
            }
            for (view in stages) {
                row {
                    ModelRow(
                        "Llama 3.2 3B",
                        FitLevel.Slow,
                        "Slow here",
                        maker = "Meta",
                        size = "3.4 GB",
                        // the footer says where the download stands: no mark on line 2
                        state = null,
                        capabilities = emptyList(),
                        downloads = null,
                        download = { DownloadPanel(view, onToggle = {}, onCancel = {}, compact = true) },
                    )
                }
            }
        }
        MarkdownText(LinkedPage, onCopyCode = {}, page = true, onLink = {})
    }
}

/** A line of a model's page that links its original, as a quantized upload's page does. */
private val LinkedPage =
    MarkdownBlocks(
        listOf(
            MarkdownBlock.Paragraph(
                listOf(
                    MarkdownSpan("Quantized from "),
                    MarkdownSpan("Qwen/Qwen3.5-4B", link = "https://huggingface.co/Qwen/Qwen3.5-4B"),
                    MarkdownSpan(" with llama.cpp."),
                ),
            ),
        ),
    )

/** Advanced's sizes with fit symbols: rows with a word under the quant, rows without, and the image reader. */
@Composable
internal fun QuantTableSamples() {
    SampleFrame {
        SheetFrame {
            QuantHeader("Quant", "Size", "Runs here")
            GroupedList(dividerInset = DividerInset.Choice) {
                row {
                    QuantRow("IQ2_XXS", "1.4 GB", selected = false, notes = true) {
                        FitSymbol(FitLevel.Great, "Runs great")
                    }
                }
                row {
                    QuantRow("Q4_K_M", "3.4 GB", selected = true, note = "Recommended") {
                        FitSymbol(FitLevel.Well, "Runs well")
                    }
                }
                row {
                    QuantRow("Q8_0", "5.2 GB", selected = false, included = true, note = "On phone") {
                        FitSymbol(FitLevel.Slow, "Slow here")
                    }
                }
            }
            QuantRow("Image reader", "675 MB", selected = false, included = true, flat = true) {
                Text("Included", color = LocalDemoColors.current.muted, style = DemoType.bodySmall)
            }
        }
    }
}

@LightDarkPreviews
@Composable
private fun QuantTablePreview() = DemoTheme { QuantTableSamples() }

@LightDarkPreviews
@Composable
private fun DownloadPanelPreview() = DemoTheme { DownloadPanelSamples() }

@LightDarkPreviews
@Composable
private fun ModelRowPreview() = DemoTheme { ModelRowSamples() }

@Preview(name = "Light, 2x", widthDp = 360, heightDp = 2400, fontScale = 2f)
@Preview(name = "Dark, 2x", widthDp = 360, heightDp = 2400, fontScale = 2f, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
private fun ModelRowLargePreview() = DemoTheme { ModelRowSamples() }

@Preview(name = "Light, 2x", widthDp = 360, fontScale = 2f)
@Preview(name = "Dark, 2x", widthDp = 360, fontScale = 2f, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
private fun DownloadPanelLargePreview() = DemoTheme { DownloadPanelSamples() }
