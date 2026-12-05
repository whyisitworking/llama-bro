package com.suhel.llamabro.demo.ui.models

import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import com.suhel.llamabro.demo.R
import com.suhel.llamabro.demo.data.settings.SearchFilters
import com.suhel.llamabro.demo.text.UiText
import com.suhel.llamabro.demo.text.Untranslated
import com.suhel.llamabro.demo.text.uiText

/** One item of the page's list, keyed so it keeps its place and motion across both modes. */
@Immutable
internal sealed interface ModelsItem {
    val key: String

    /** An item drawn as one lazy item of its own: every kind but [HubRows], which stands for many. */
    sealed interface Single : ModelsItem

    /** The searches to tap while nothing is typed: the recent ones, then the suggested ones (D250). */
    data class Searches(val queries: List<String>) : Single {
        override val key get() = "searches"
    }

    data class Label(val text: UiText, val note: UiText? = null) : Single {
        override val key get() = "label:$text"
    }

    data class Row(val entry: ModelEntry, val fromHub: Boolean = false) : Single {
        override val key get() = (if (fromHub) "hub:" else "") + ModelEntry.listKey(entry)
    }

    /** The one model a phone with none is offered first. */
    data class Pick(val entry: ModelEntry) : Single {
        override val key get() = ModelEntry.listKey(entry)
    }

    /** "Too big for this phone (2)", which opens and closes the rows under it. */
    data class TooBig(val count: Int, val open: Boolean) : Single {
        override val key get() = MODELS_TOO_BIG
    }

    /** The downloads under way, which open Downloads; search lists them as rows instead. */
    data object Strip : Single {
        override val key get() = MODELS_STRIP
    }

    /** Where Hugging Face's paged rows go, each drawn lazily as the list nears it (models-search design §1). */
    data object HubRows : ModelsItem {
        override val key get() = "hub_rows"
    }

    /** One plain line where content would be (§5, "Notices"), with its [action]'s words when it has one. */
    data class Line(
        override val key: String,
        val text: UiText,
        val action: UiText? = null,
        val does: LineAction = LineAction.None,
    ) : Single

    /** The filters that aren't at their defaults, named under the Hub's label, with Reset (models-search design §5). */
    data class Filters(val text: UiText) : Single {
        override val key get() = HUB_FILTERS
    }
}

/** What a [ModelsItem.Line]'s action does. */
internal enum class LineAction {
    None,

    /** Asks the Hub again for the search. */
    Retry,

    /** Retries the next page that failed under the rows. */
    More,

    /** Drops "Fits this phone" for any size, where nothing fits this phone. */
    AnySize,
}

/**
 * The page's list in order, a pure function of [page]: in browse the downloads, the models on the phone with what they
 * take, and the models the catalog offers, those too big for this phone folded unless [tooBigOpen]; in search the
 * recent searches before typing, the downloads and the models on the phone narrowed to the query under the same labels,
 * the catalog's other matches, and Hugging Face's part. A model listed twice by overlapping data keeps its first place,
 * so the list never has one key twice (A8).
 */
internal fun modelsItems(page: ModelsPage, tooBigOpen: Boolean = false): List<ModelsItem> {
    val items = mutableListOf<ModelsItem>()
    val browse = page.browse
    if (page.searching) {
        val search = page.search
        if (search.query.isBlank()) items += ModelsItem.Searches(searchChips(search.recent))
        items.group(DOWNLOADING, null, search.downloading)
        items.group(ON_THIS_PHONE, browse?.storage?.let(::storageNote), search.onPhone)
        // every catalog model whose name matches, also one too big for this phone
        items.group(FROM_CATALOG, null, search.suggested)
        items.hubPart(search.hub, page.filters)
    } else if (browse != null) {
        if (browse.downloading.isEmpty() && browse.onPhone.isEmpty() && !page.intro) {
            items += ModelsItem.Line("empty", NO_CHAT_MODELS)
        }
        if (browse.downloading.isNotEmpty()) items += ModelsItem.Strip
        items.group(ON_THIS_PHONE, browse.storage?.let(::storageNote), browse.onPhone)
        items.offered(browse, tooBigOpen)
    }
    return items.distinctBy { it.key }
}

/** The catalog's models the phone doesn't have: the pick for a phone with none, the rest, and the too big ones. */
private fun MutableList<ModelsItem>.offered(browse: Browse, tooBigOpen: Boolean) {
    browse.pick?.let {
        add(ModelsItem.Label(PICK))
        browse.shortOnMemory?.let { short -> add(ModelsItem.Line("short", shortOnMemoryLine(short))) }
        add(ModelsItem.Pick(it))
    }
    if (browse.suggestionsOnPhone) {
        add(ModelsItem.Label(ADD_ONE))
        add(ModelsItem.Line("suggestions-on-phone", HAVE_EVERY))
    } else {
        group(if (browse.pick != null) OR_PICK else ADD_ONE, null, browse.suggested)
    }
    if (browse.tooBig.isNotEmpty()) {
        add(ModelsItem.TooBig(browse.tooBig.size, tooBigOpen))
        if (tooBigOpen) browse.tooBig.forEach { add(ModelsItem.Row(it)) }
    }
}

private fun MutableList<ModelsItem>.group(label: UiText, note: UiText?, entries: List<ModelEntry>) {
    if (entries.isEmpty()) return
    add(ModelsItem.Label(label, note))
    entries.forEach { add(ModelsItem.Row(it)) }
}

/**
 * Hugging Face's part under its label: its rows, or one line saying why there are none, with Try again where it helps.
 * Rows the local part already lists are left out (§7); when that leaves none, nothing is said, label and all, unless
 * a filter isn't at its default: then the label stays with its line naming the filters, so Reset is always at hand.
 */
private fun MutableList<ModelsItem>.hubPart(answer: HubAnswer, filters: SearchFilters) {
    val rows =
        when (answer) {
            is HubAnswer.Loading -> answer.rows
            is HubAnswer.Rows -> answer.rows
            else -> 0
        }
    val line =
        when (answer) {
            HubAnswer.None -> {
                ModelsItem.Line(HUB_NOTICE, NO_MATCHES)
            }

            is HubAnswer.Failed -> {
                ModelsItem.Line(HUB_NOTICE, SEARCH_FAILED, tryAgain.takeIf { answer.retryable }, LineAction.Retry)
            }

            HubAnswer.Offline -> {
                ModelsItem.Line(HUB_NOTICE, OFFLINE_LINE, tryAgain, LineAction.Retry)
            }

            // the phone's cap is under any model (F176, D128): "No models match" would blame the name; this says why
            HubAnswer.NothingFits -> {
                ModelsItem.Line(HUB_NOTICE, NOTHING_FITS, uiText(R.string.common_any_size), LineAction.AnySize)
            }

            // a later page failed (offline or the Hub refused while scrolling): the rows stay, the line asks again
            is HubAnswer.Rows if answer.moreFailed -> {
                ModelsItem.Line(HUB_MORE, MORE_FAILED, tryAgain, LineAction.More)
            }

            else -> {
                null
            }
        }
    val named = filtersLine(filters).takeIf { answer != HubAnswer.Idle }
    if (rows == 0 && line == null && named == null) return
    add(ModelsItem.Label(FROM_HUB))
    named?.let { add(ModelsItem.Filters(it)) }
    if (rows > 0) add(ModelsItem.HubRows)
    line?.let(::add)
}

private val tryAgain = uiText(R.string.common_try_again)

/**
 * Searches that find good models on Hugging Face by name: the families the catalog draws on and two kinds a name says
 * ("Coder", "VL" for vision). Plain searches, tapped as a recent one is: the filters can only ask for vision (D250).
 */
@Untranslated("model families' and kinds' names, searched for on Hugging Face as written")
internal val SuggestedSearches =
    listOf("Qwen", "Gemma", "Llama", "Phi", "SmolLM", "LFM", "Mistral", "Granite", "Coder", "VL")

/** The [recent] searches, newest first, then each suggestion they don't already hold (D250). */
internal fun searchChips(recent: List<String>): List<String> {
    val had = recent.map { it.lowercase() }.toSet()
    return recent + SuggestedSearches.filter { it.lowercase() !in had }
}
