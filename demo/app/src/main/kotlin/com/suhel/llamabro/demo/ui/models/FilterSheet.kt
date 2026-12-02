package com.suhel.llamabro.demo.ui.models

import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import com.suhel.llamabro.demo.data.settings.FiltersChange
import com.suhel.llamabro.demo.data.settings.SearchFilters
import com.suhel.llamabro.demo.data.settings.SearchOrder
import com.suhel.llamabro.demo.data.settings.SizeFilter
import com.suhel.llamabro.demo.designsystem.components.SwitchRow
import com.suhel.llamabro.demo.designsystem.components.TextAction
import com.suhel.llamabro.demo.designsystem.patterns.sheets.NumberRange
import com.suhel.llamabro.demo.designsystem.patterns.sheets.OptionSections
import com.suhel.llamabro.demo.designsystem.patterns.sheets.OptionsBody
import com.suhel.llamabro.demo.designsystem.patterns.sheets.OptionsSheet
import com.suhel.llamabro.demo.models.Format
import java.math.BigDecimal
import java.math.RoundingMode

// The search's filters (models-search design §5): the sheet the field's filter action opens, and their words.

internal const val FILTER_SHEET = "filter_sheet"
internal const val RANGE_NOT_NUMBERS = "Enter both sizes as numbers."
internal const val RANGE_NOT_POSITIVE = "Both must be more than 0."
internal const val RANGE_REVERSED = "From must be no more than To."

/** The sort's words, in the order the sheet offers them (models-search design §5). */
internal val SearchOrder.words: String
    get() =
        when (this) {
            SearchOrder.MostDownloaded -> "Most downloaded"
            SearchOrder.Trending -> "Trending"
            SearchOrder.MostLiked -> "Most liked"
            SearchOrder.Newest -> "Newest"
            SearchOrder.RecentlyUpdated -> "Recently updated"
        }

private val sizeChoices = listOf("Fits this phone", "Any size", "Custom")

/**
 * The filters that differ from the defaults, named in one line under "From Hugging Face" ("Newest · Any size"); null
 * when every one is at its default, so the defaults are never spelled out.
 */
internal fun filtersLine(filters: SearchFilters): String? =
    Format
        .dotted(
            filters.sort.takeIf { it != SearchOrder.MostDownloaded }?.words,
            when (val size = filters.size) {
                SizeFilter.FitsPhone -> null
                SizeFilter.Any -> "Any size"
                is SizeFilter.Range -> rangeWords(size)
            },
            "Sees images".takeIf { filters.seesImages },
        ).ifEmpty { null }

/** A range as the person typed it, in billions: "1–4 B", or with an open end (an older setting) "Up to 4 B". */
internal fun rangeWords(range: SizeFilter.Range): String {
    val min = range.min?.let(::billions)
    val max = range.max?.let(::billions)
    return when {
        min != null && max != null -> "$min–$max B"
        max != null -> "Up to $max B"
        min != null -> "From $min B"
        else -> "Any size"
    }
}

/** A parameter count in billions, as few digits as it needs: 1500000000 is "1.5". */
private fun billions(count: Long): String =
    BigDecimal
        .valueOf(count)
        .divide(BigDecimal.valueOf(BILLION), 2, RoundingMode.HALF_UP)
        .stripTrailingZeros()
        .toPlainString()

/** What the custom range's two fields hold: text, so a half-typed "1." stays as typed. */
@Immutable
internal data class RangeDraft(val min: String = "1", val max: String = "4") {
    /** Whether the two make a range: two numbers of billions, both more than 0, the first no more than the second. */
    val check: RangeCheck
        get() {
            val low = min.billionsOrNull()
            val high = max.billionsOrNull()
            if (low == null || high == null) return RangeCheck.Invalid(RANGE_NOT_NUMBERS)
            return when {
                low <= 0 || high <= 0 -> RangeCheck.Invalid(RANGE_NOT_POSITIVE)
                low > high -> RangeCheck.Invalid(RANGE_REVERSED)
                else -> RangeCheck.Valid(SizeFilter.Range(low, high))
            }
        }

    companion object {
        /** The range in use as the fields show it, else the 1 to 4 billion a phone usually runs. */
        fun of(size: SizeFilter): RangeDraft =
            if (size is SizeFilter.Range) {
                RangeDraft(size.min?.let(::billions).orEmpty(), size.max?.let(::billions).orEmpty())
            } else {
                RangeDraft()
            }

        val Saver = listSaver<RangeDraft, String>({ listOf(it.min, it.max) }, { RangeDraft(it[0], it[1]) })
    }
}

/** A count from "1.5" or "1,5" billions; null for anything that isn't a number. */
private fun String.billionsOrNull(): Long? =
    trim()
        .replace(',', '.')
        .toBigDecimalOrNull()
        ?.multiply(BigDecimal.valueOf(BILLION))
        ?.setScale(0, RoundingMode.HALF_UP)
        ?.toLong()

private const val BILLION = 1_000_000_000L

/** The custom range's two fields read: a range to search, or why not. */
internal sealed interface RangeCheck {
    data class Valid(val range: SizeFilter.Range) : RangeCheck

    data class Invalid(val reason: String) : RangeCheck
}

/**
 * The search's filters in a sheet over the page: each choice applies at once (the list behind it follows) and Reset
 * puts the defaults back; a drag, the scrim or Back closes it. A plain sheet: it is short enough not to need to grow.
 */
@Composable
internal fun FilterSheet(filters: SearchFilters, onFilters: (FiltersChange) -> Unit, onDismiss: () -> Unit) {
    val options = rememberFilterOptions(filters, onFilters)
    OptionsSheet(FILTERS_TITLE, onDismiss, options.reset, !filters.isDefault, Modifier.testTag(FILTER_SHEET)) {
        options.draw(this)
    }
}

/** The sheet's contents, without the window. */
@Composable
internal fun ColumnScope.FilterSheetContent(filters: SearchFilters, onFilters: (FiltersChange) -> Unit) {
    val options = rememberFilterOptions(filters, onFilters)
    OptionsBody(FILTERS_TITLE, options.reset, !filters.isDefault) { options.draw(this) }
}

private const val FILTERS_TITLE = "Search filters"

/** The sheet's sections, and its reset. */
private class FilterOptions(val reset: TextAction, val draw: OptionSections.() -> Unit)

/**
 * The filters as the sheet's sections. The only state is what the range's fields hold ([RangeDraft]); the chosen
 * size, the check and the line under the fields are read from it and from [filters], and a valid range is applied as
 * it is typed, so an invalid one leaves the last valid range searched and says why.
 */
@Composable
private fun rememberFilterOptions(filters: SearchFilters, onFilters: (FiltersChange) -> Unit): FilterOptions {
    var draft by rememberSaveable(stateSaver = RangeDraft.Saver) { mutableStateOf(RangeDraft.of(filters.size)) }
    val edit: (RangeDraft) -> Unit = { next ->
        draft = next
        (next.check as? RangeCheck.Valid)?.let { valid -> onFilters { it.copy(size = valid.range) } }
    }
    val reset =
        TextAction("Reset to defaults") {
            draft = RangeDraft()
            onFilters { SearchFilters() }
        }
    return FilterOptions(reset) {
        chips("Sort", SearchOrder.entries.map { it.words }, filters.sort.ordinal, { index ->
            onFilters { it.copy(sort = SearchOrder.entries[index]) }
        })
        chips("Size", sizeChoices, sizeIndex(filters.size), { index ->
            when (index) {
                0 -> onFilters { it.copy(size = SizeFilter.FitsPhone) }

                1 -> onFilters { it.copy(size = SizeFilter.Any) }

                // a range to search at once: the fields' own if they make one, else the usual 1 to 4 billion
                else -> edit(draft.takeIf { it.check is RangeCheck.Valid } ?: RangeDraft())
            }
        }, (filters.size as? SizeFilter.Range)?.let { numberRange(draft, it, edit) })
        list {
            row {
                SwitchRow(
                    "Sees images",
                    filters.seesImages,
                    { on -> onFilters { it.copy(seesImages = on) } },
                    // many uploads leave the Hub's tag blank: it can include, never safely exclude (models-search)
                    subtitle = "Only models tagged as taking pictures.",
                )
            }
        }
    }
}

/** The custom range: From and To in billions, and while they don't make a range, why, and what is still searched. */
private fun numberRange(draft: RangeDraft, range: SizeFilter.Range, edit: (RangeDraft) -> Unit) =
    NumberRange(
        draft.min,
        draft.max,
        onFrom = { edit(draft.copy(min = it)) },
        onTo = { edit(draft.copy(max = it)) },
        unit = "B",
        problem = (draft.check as? RangeCheck.Invalid)?.let { "${it.reason} Still ${rangeWords(range)}." },
        problemTag = "range_problem",
    )

/** Which size choice [size] is: Fits this phone, Any size or Custom. */
private fun sizeIndex(size: SizeFilter): Int =
    when (size) {
        SizeFilter.FitsPhone -> 0
        SizeFilter.Any -> 1
        is SizeFilter.Range -> 2
    }
