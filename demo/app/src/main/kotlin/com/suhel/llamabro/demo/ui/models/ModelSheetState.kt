package com.suhel.llamabro.demo.ui.models

import androidx.compose.runtime.Immutable
import com.suhel.llamabro.demo.designsystem.patterns.chat.MarkdownBlocks
import com.suhel.llamabro.demo.designsystem.patterns.models.DownloadView
import com.suhel.llamabro.demo.models.Capability
import com.suhel.llamabro.demo.models.FitView
import com.suhel.llamabro.demo.models.Format
import com.suhel.llamabro.demo.models.LibraryModel
import com.suhel.llamabro.demo.models.SizeTier

/**
 * The card's header: the name, "by [maker]", the [repo] on its own line, what the model can do, and how it runs here
 * ([fit], spelled out only here; null until the phone's facts and a file are known).
 */
@Immutable
data class CardHeader(
    val name: String,
    val maker: String?,
    val repo: String,
    val capabilities: List<Capability>,
    val fit: FitView?,
    /** No maker yet, but one may still arrive: the "by …" line keeps its height. */
    val makerReserved: Boolean = false,
)

/**
 * The one state line: "Not on this phone", "On this phone · 3.4 GB", which names the quant too in Advanced or when the
 * phone has several sizes; null while a download runs, which the pinned ring panel alone describes.
 */
@Immutable
data class CardState(val text: String?)

/**
 * One quant of the size choice: its whole size, how it runs here, and under its name "On phone", or which of the
 * three sizes it is ([tier]: "Smaller", "Recommended", "Best quality", D252).
 */
@Immutable
data class QuantView(
    val quant: String,
    val bytes: Long,
    val fit: FitView?,
    val tier: SizeTier?,
    val onPhone: Boolean,
)

/** Why the choice has no sizes to offer, said in its place. */
@Immutable
sealed interface ChoiceNotice {
    data class Failed(val retryable: Boolean) : ChoiceNotice

    /** The catalog's own size is shown; the listing of the others couldn't be read. */
    data class OtherSizes(val retryable: Boolean) : ChoiceNotice

    data object NoFile : ChoiceNotice
}

/** The size choice: every quant (D252), the quant [selected], the image reader's size. */
@Immutable
data class ChoiceView(
    val quants: List<QuantView>,
    val selected: String?,
    val readerBytes: Long?,
    val notice: ChoiceNotice? = null,
    /**
     * The line that a size is already on the phone, when the choice was opened by "Another size": muted, and also why
     * that size isn't the one selected, beside a Done that closes the choice.
     */
    val alreadyHere: String? = null,
)

/** The model's page under the card's own parts; nothing while it isn't known. */
@Immutable
sealed interface PageView {
    data object Unknown : PageView

    data class Markdown(val blocks: MarkdownBlocks) : PageView

    data object None : PageView

    data class Failed(val retryable: Boolean) : PageView
}

/**
 * The pinned foot (docs/design/models-page.md §4.5): one button tall, and on the phone taller by its text actions. Each
 * of its states has at most one filled button.
 */
@Immutable
sealed interface CardFoot {
    /**
     * "Download · about 8 min": [lead] says what it does, the size being chosen just above it (D252), and [time] how
     * long it takes, a line of its own at large font.
     */
    data class Get(val lead: String, val enabled: Boolean, val time: String? = null) : CardFoot {
        val label: String get() = Format.dotted(lead, time)
    }

    /** The ring panel, the same words as the row's. */
    data class Download(val view: DownloadView) : CardFoot

    /**
     * "Start a chat" when the model [chats], and its text actions: "Another size" when the upload has one not on the
     * phone ([another]), "Use for new chats", and "Remove", which deletes [model] and nothing else. The last two need
     * [model], the file as the library lists it: null for a moment after it lands.
     */
    data class OnPhone(val model: LibraryModel?, val chats: Boolean, val another: Boolean) : CardFoot {
        val canBeDefault: Boolean get() = chats && model != null && model.chats && !model.isDefault
    }

    data object CantChat : CardFoot
}

/** The whole card, drawn final from local data: each part sits in the same place in every state. */
@Immutable
data class CardView(
    val header: CardHeader,
    val state: CardState,
    val choice: ChoiceView?,
    val page: PageView,
    val foot: CardFoot,
)
