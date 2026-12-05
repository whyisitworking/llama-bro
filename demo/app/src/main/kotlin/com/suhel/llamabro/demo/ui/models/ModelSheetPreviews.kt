package com.suhel.llamabro.demo.ui.models

import android.content.res.Configuration
import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.tooling.preview.PreviewParameter
import androidx.compose.ui.tooling.preview.PreviewParameterProvider
import com.suhel.llamabro.demo.R
import com.suhel.llamabro.demo.designsystem.components.SheetFrame
import com.suhel.llamabro.demo.designsystem.layout.gutterPadding
import com.suhel.llamabro.demo.designsystem.patterns.models.DownloadStage
import com.suhel.llamabro.demo.models.Capability
import com.suhel.llamabro.demo.models.Format
import com.suhel.llamabro.demo.models.SizeTier
import com.suhel.llamabro.demo.text.UiText
import com.suhel.llamabro.demo.text.uiText
import com.suhel.llamabro.demo.ui.chat.Markdown
import com.suhel.llamabro.demo.ui.preview.DemoPreviews
import com.suhel.llamabro.demo.ui.preview.PreviewFrame

// Previews of ModelSheet.kt: every state of the card and every foot, in light and dark, and at 2x.

/** The card's states, built as its view model builds them, for the previews and the layout test. */
internal object CardPreviews {
    private const val READER = 675_569_344L
    private val data = ModelsPreviewData

    private val quants =
        listOf(
            QuantView("Q3_K_M", data.q3.bytes + READER, data.great, SizeTier.Smaller, onPhone = false),
            QuantView("Q4_K_M", data.q4.bytes + READER, data.well, SizeTier.Recommended, onPhone = false),
            QuantView("Q8_0", data.q8.bytes + READER, data.slow, SizeTier.Best, onPhone = false),
            QuantView("BF16", data.bf16.bytes + READER, data.tooBig, null, onPhone = false),
        )
    val sizes = ChoiceView(quants, "Q4_K_M", READER)
    private val header =
        CardHeader(data.deep.name, data.deep.maker, data.deep.repo, data.deep.capabilities, data.well)
    val page =
        PageView.Markdown(
            Markdown.parsePage(
                "<p align=\"center\"><img src=\"logo.png\"/></p>\n\n# Qwen3.5-4B\n\n" +
                    "Qwen3.5 is the latest generation of **Qwen** models.\n\n## Highlights\n\n" +
                    "| Benchmark | Qwen3.5-4B | Qwen3-4B |\n|---|---|---|\n| MMLU | 79.1 | 75.3 |",
                dropHeading = data.deep.name,
            ),
        )
    private val download = uiText(R.string.models_download)
    private val get = CardFoot.Get(download, enabled = true, time = uiText(R.string.format_about_minutes, 8))
    private val getSmaller = CardFoot.Get(download, enabled = true, time = uiText(R.string.format_about_minutes, 6))
    private val arrived = Format.arrivedText(900_000_000, 3_400_000_000)
    private val onPhone = Format.dottedText(uiText(R.string.common_on_this_phone), Format.sizeText(3_400_000_000))

    val notHere = CardView(header, CardState(uiText(R.string.models_not_on_phone)), sizes, page, get)

    private fun downloading(stage: DownloadStage, detail: UiText, kept: UiText? = null) =
        notHere.copy(
            // no state line while a download runs: the ring panel says it
            state = CardState(null),
            choice = null,
            foot = CardFoot.Download(DownloadLine(stage, "Q4_K_M", 0.27f, detail, kept)),
        )

    val states: List<Pair<String, CardView>> =
        listOf(
            "Not on this phone" to notHere,
            "Smaller selected" to
                notHere.copy(
                    choice = sizes.copy(selected = "Q3_K_M"),
                    foot = getSmaller,
                ),
            "Not yet listed" to
                notHere.copy(
                    header = header.copy(fit = null),
                    choice = sizes.copy(quants = emptyList(), selected = null),
                    page = PageView.Unknown,
                    foot = CardFoot.Get(download, enabled = false),
                ),
            // offline with the catalog's own size known: it is the Recommended size, selected, and the others wait
            // for the network
            "Offline, the catalog's size" to
                notHere.copy(
                    choice =
                        sizes.copy(
                            quants = listOf(quants[1]),
                            selected = quants[1].quant,
                            notice = ChoiceNotice.OtherSizes(retryable = true),
                        ),
                    page = PageView.Failed(retryable = true),
                ),
            "Couldn't list" to
                notHere.copy(
                    choice = sizes.copy(quants = emptyList(), notice = ChoiceNotice.Failed(retryable = true)),
                    page = PageView.Failed(retryable = true),
                    foot = CardFoot.Get(download, enabled = false),
                ),
            "One size in the upload" to notHere.copy(choice = sizes.copy(quants = listOf(quants[1]))),
            "Downloading" to
                downloading(DownloadStage.Downloading, Format.dottedText(arrived, Format.timeLeftLine(240))),
            "Paused" to downloading(DownloadStage.Paused, arrived),
            "Waiting" to downloading(DownloadStage.Waiting, uiText(R.string.models_download_after, "Gemma 3 4B")),
            // the bytes kept, with the ring frozen at them
            "Stopped" to
                downloading(
                    DownloadStage.Stopped,
                    uiText(R.string.limit_connection_dropped),
                    uiText(R.string.models_download_kept, arrived),
                ),
            "On this phone" to
                notHere.copy(
                    state = CardState(onPhone),
                    choice = null,
                    foot = CardFoot.OnPhone(data.deepOnPhone, chats = true, another = true),
                ),
            "Another size" to
                notHere.copy(
                    state = CardState(onPhone),
                    // Q4_K_M is on the phone in both lists, as the app derives it (the card's fixture note)
                    choice =
                        sizes.copy(
                            quants = quants.map { if (it.quant == "Q4_K_M") it.copy(onPhone = true) else it },
                            selected = "Q3_K_M",
                            alreadyHere = uiText(R.string.models_quant_already_here, "Q4_K_M"),
                        ),
                    foot = getSmaller,
                ),
            "Can't chat" to
                CardView(
                    CardHeader(
                        data.embedder.name,
                        data.embedder.maker,
                        data.embedder.repo,
                        // the state line says it can't chat; no "Embeddings, not chat" word too
                        data.embedder.capabilities - Capability.Embeddings,
                        null,
                    ),
                    CardState(uiText(R.string.models_not_for_chat_embedding)),
                    null,
                    PageView.None,
                    CardFoot.CantChat,
                ),
        )
}

internal class CardStates : PreviewParameterProvider<Pair<String, CardView>> {
    override val values = CardPreviews.states.asSequence()

    override fun getDisplayName(index: Int): String = CardPreviews.states[index].first
}

@Composable
private fun CardInFrame(view: CardView, actions: CardActions = CardActions(), opening: String? = null) {
    PreviewFrame {
        Column(Modifier.gutterPadding()) {
            SheetFrame(pinned = { CardFootView(view.foot, actions) }) { CardBody(view, actions, opening = opening) }
        }
    }
}

/** A card in its stack (D156): the root (no Back), a card a link opened (Back), and one whose link is being opened. */
internal class StackedCards : PreviewParameterProvider<StackedCard> {
    override val values =
        sequenceOf(
            StackedCard("Root card", CardActions()),
            StackedCard("Stacked card", CardActions(onBack = {})),
            StackedCard("Opening a link", CardActions(onBack = {}), opening = "Qwen/Qwen3.5-4B"),
        )

    override fun getDisplayName(index: Int): String = values.elementAt(index).name
}

internal class StackedCard(val name: String, val actions: CardActions, val opening: String? = null)

@DemoPreviews
@Composable
internal fun StackedCardPreview(
    @PreviewParameter(StackedCards::class) card: StackedCard,
) = CardInFrame(CardPreviews.notHere, card.actions, card.opening)

@DemoPreviews
@Composable
internal fun ModelCardPreview(
    @PreviewParameter(CardStates::class) state: Pair<String, CardView>,
) = CardInFrame(state.second)

@Preview(name = "Light, 2x", widthDp = 360, fontScale = 2f)
@Preview(name = "Dark, 2x", widthDp = 360, fontScale = 2f, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
internal fun ModelCardLargeTextPreview(
    @PreviewParameter(CardStates::class) state: Pair<String, CardView>,
) = CardInFrame(state.second)
