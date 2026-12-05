package com.suhel.llamabro.demo.ui.models

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import com.suhel.llamabro.demo.R
import com.suhel.llamabro.demo.designsystem.components.DemoIcons
import com.suhel.llamabro.demo.designsystem.patterns.models.DownloadPanel
import com.suhel.llamabro.demo.designsystem.patterns.models.FitLevel
import com.suhel.llamabro.demo.designsystem.patterns.models.ModelRow
import com.suhel.llamabro.demo.designsystem.testing.CountRecompositions
import com.suhel.llamabro.demo.models.Capability
import com.suhel.llamabro.demo.models.DownloadStatus
import com.suhel.llamabro.demo.models.FitView
import com.suhel.llamabro.demo.models.Format
import com.suhel.llamabro.demo.models.LibraryModel
import com.suhel.llamabro.demo.models.Names
import com.suhel.llamabro.demo.text.UiText
import com.suhel.llamabro.demo.text.asUiText
import com.suhel.llamabro.demo.text.resolve
import com.suhel.llamabro.demo.text.uiText

// The Models page's parts that are not the page: one model as a row, its words.

/** Every row of the page is tagged so: suggestions, results, downloads, models on the phone. */
internal const val MODEL_ROW = "model_row"

/**
 * A model as the page's one row (docs/design/models-page.md §3, D123): [ModelEntry] mapped to [ModelRow]'s typed
 * slots. The fit as a symbol only (its words are taught in "What's a model?"); line 2 the [size], the whole download,
 * a Hugging Face result's [downloads], whether its repo has a file here, the capabilities as icons, "Default" and the
 * maker (D251); and while
 * its repo downloads ([state]'s view), the compact ring panel, there in every download stage so the row keeps one
 * height.
 */
@Composable
internal fun EntryRow(
    entry: ModelEntry,
    fit: FitView?,
    size: SizeText?,
    state: RowState?,
    downloads: String?,
    onClick: () -> Unit,
    onToggle: () -> Unit,
    onCancel: () -> Unit,
    modifier: Modifier = Modifier,
) {
    // counted by model, as the tests that watch one row's ticks name it
    CountRecompositions("model-${entry.groupKey}")
    val download = state?.download
    ModelRow(
        name = offeredName(entry, state).resolve(),
        fit = if (entry.canChat) fit?.label?.level() else FitLevel.CantChat,
        fitDescription = (if (entry.canChat) fit?.label?.text() else cantChat)?.resolve().orEmpty(),
        // line 2 never renders empty: with no maker and no size known, the repo's owner,
        // through the one maker map
        maker = entry.maker ?: Names.makerOf(entry.repo, entry.repo.substringBefore('/')).takeIf { size == null },
        size = size?.text()?.resolve(),
        state = stateWord(entry)?.resolve(),
        capabilities = capabilities(entry).map { (icon, words) -> icon to words.resolve() },
        downloads = downloads,
        modifier = modifier.testTag(MODEL_ROW),
        onPhone = hasFileHere(entry, state),
        onClick = onClick,
        download = download?.let { line -> { DownloadPanel(line.view(), onToggle, onCancel, compact = true) } },
    )
}

/** A model the catalog offers says what it is best for, "Writing · Gemma 3 4B"; one here or arriving, its name. */
internal fun offeredName(entry: ModelEntry, state: RowState?): UiText {
    // a model on the phone, or arriving, has its file's key
    val here = entry.key != null || state?.badge == RowBadge.OnPhone
    val offered = !here && state?.download == null
    return Format.dottedText(entry.catalog?.purpose?.takeIf { offered }, entry.name.asUiText())
}

/** "3.4 GB", for a size known or guessed from the parameter count alike: the number alone (D254). */
internal fun SizeText.text(): UiText =
    when (this) {
        is SizeText.Exact -> Format.sizeText(bytes)
        is SizeText.About -> Format.sizeText(bytes)
    }

/**
 * The state's word on line 2 (§3): a model on the phone says only whether new chats use it ("Default"); under "On this
 * phone" a mark would repeat the label.
 */
internal fun stateWord(entry: ModelEntry): UiText? =
    uiText(R.string.common_default).takeIf { entry.onPhone && entry.isDefault }

/**
 * Whether line 2 has the phone (D251): a row other than one under "On this phone" whose repo has a file here. While a
 * download's footer is there, the footer alone says where it stands ("Downloading · Q4_K_M").
 */
internal fun hasFileHere(entry: ModelEntry, state: RowState?): Boolean =
    !entry.onPhone && state?.download == null && state?.badge == RowBadge.OnPhone

/**
 * A Hugging Face result's downloads as line 2 shows them by their icon ("1.2M"); nothing on any other row, whose
 * maker and size say enough (D123: the less text, the better).
 */
internal fun factOf(entry: ModelEntry, fromHub: Boolean): String? =
    entry.downloads?.takeIf { fromHub && !entry.onPhone }?.let(Format::downloads)

/**
 * What the row can do, as icons in the one fixed order, each with its words. A model that can't chat shows none: its
 * fit symbol already says so, and an embeddings glyph beside it said it twice.
 */
internal fun capabilities(row: ModelEntry): List<Pair<ImageVector, UiText>> =
    if (!row.canChat) {
        emptyList()
    } else {
        Capability.entries.filter { it in row.capabilities }.map { it.icon() to it.words() }
    }

internal fun Capability.icon(): ImageVector =
    when (this) {
        Capability.Thinks -> DemoIcons.CapabilityThinks
        Capability.Talks -> DemoIcons.CapabilityTalks
        Capability.SeesImages -> DemoIcons.CapabilityImages
        Capability.Coding -> DemoIcons.CapabilityCode
        Capability.Embeddings -> DemoIcons.CapabilityEmbeddings
    }

/** What a screen reader says for each icon; the screen shows the icon alone (D123). */
internal fun Capability.words(): UiText =
    uiText(
        when (this) {
            Capability.Thinks -> R.string.models_capability_thinks
            Capability.Talks -> R.string.models_capability_talks
            Capability.SeesImages -> R.string.common_sees_images
            Capability.Coding -> R.string.models_capability_code
            Capability.Embeddings -> R.string.models_capability_embeddings
        },
    )

/** The fit word of a model that can't chat, beside the four [FitLabel] words. */
internal val cantChat: UiText = uiText(R.string.models_fit_cant_chat)

/** A model on the phone as the question of its removal names it: its name and what removing it frees. */
internal fun ModelEntry.libraryModel(): LibraryModel? =
    key?.let {
        val total = size?.bytes ?: 0L
        val model = size?.modelBytes ?: total
        LibraryModel(it, name, model, lastUsed, isDefault, readerBytes = total - model)
    }

internal fun DownloadStatus.Downloading.fraction(): Float = bytesDone.toFloat() / bytesTotal.coerceAtLeast(1)

/**
 * [name] with a no-break space before its last word, so a title never breaks the name from its size ("Remove
 * Qwen3.5 / 4B?" at 2x): the line breaks before the name instead.
 */
internal fun keepSizeWithName(name: String): String {
    val at = name.lastIndexOf(' ')
    return if (at <= 0) name else name.substring(0, at) + NO_BREAK_SPACE + name.substring(at + 1)
}

private const val NO_BREAK_SPACE = '\u00A0'
