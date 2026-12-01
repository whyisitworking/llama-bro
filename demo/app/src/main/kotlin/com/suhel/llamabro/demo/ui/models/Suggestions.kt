package com.suhel.llamabro.demo.ui.models

import com.suhel.llamabro.demo.models.DeviceFacts
import com.suhel.llamabro.demo.models.FitLabel

/**
 * The catalog's models the phone doesn't have, as the Models page offers them. Each is in one place: the [pick], the
 * [rest] best first, or [tooBig], which holds every one too big for this phone but a pick.
 */
internal data class Suggestions(
    val pick: ModelEntry? = null,
    /** No model runs great or well here, so the [pick] is the smallest. */
    val short: Boolean = false,
    val rest: List<ModelEntry> = emptyList(),
    val tooBig: List<ModelEntry> = emptyList(),
)

/**
 * Sorts [untaken] for [phone]. A phone with no model yet ([first]) gets a pick: the first that runs great or well, best
 * first, else the smallest. Nothing is sorted before the phone's facts are read.
 */
internal fun suggestionsOf(untaken: List<ModelEntry>, phone: DeviceFacts?, first: Boolean): Suggestions {
    if (phone == null) return Suggestions()
    val ranked = bestFirst(untaken, phone)
    val good = ranked.firstOrNull { label(it, phone) in GOOD }
    val pick = if (first) good ?: untaken.minByOrNull { it.size?.bytes ?: Long.MAX_VALUE } else null
    val (tooBig, rest) = ranked.filter { it != pick }.partition { label(it, phone) == FitLabel.TooBig }
    return Suggestions(pick, short = pick != null && good == null, rest, tooBig)
}
