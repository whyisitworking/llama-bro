package com.suhel.llamabro.demo.ui.settings

import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import com.suhel.llamabro.demo.chat.KnobSource
import com.suhel.llamabro.demo.chat.KnobValue
import com.suhel.llamabro.demo.data.settings.Knob
import com.suhel.llamabro.demo.designsystem.components.GroupScope
import com.suhel.llamabro.demo.designsystem.components.SliderRow
import com.suhel.llamabro.demo.designsystem.components.TypedValue
import com.suhel.llamabro.demo.designsystem.components.ValueEntry
import com.suhel.llamabro.demo.text.resolve
import kotlin.math.roundToInt

/**
 * Every knob as a row of a [GroupedList][com.suhel.llamabro.demo.designsystem.components.GroupedList], on a model's
 * page and in a chat's sheet: what it does, its value on a slider or typed, and the value's [note], if its source has
 * one. A value this place set ([own]) has Reset, which is [onChange] with null.
 */
fun GroupScope.knobRows(
    values: Map<Knob, KnobValue>,
    own: KnobSource,
    note: (KnobSource) -> String?,
    onChange: (Knob, Float?) -> Unit,
) {
    for ((knob, v) in values) {
        row(key = knob) {
            val resources = LocalResources.current
            SliderRow(
                stringResource(knob.label),
                v.value,
                { knob.format(it).resolve(resources) },
                knob.min..knob.max,
                steps = ((knob.max - knob.min) / knob.step).roundToInt() - 1,
                onValueChange = { onChange(knob, it) },
                Modifier.testTag("knob_${knob.key}"),
                stop = knob::snap,
                detail = knob.meaning,
                note = note(v.source),
                onReset = { onChange(knob, null) }.takeIf { v.source == own },
                entry = ValueEntry(knob.limits, knob::typed) { onChange(knob, it) },
            )
        }
    }
}

/** On a model's page: only a value changed there says so. */
fun modelNote(source: KnobSource): String? =
    when (source) {
        KnobSource.Chat, KnobSource.Model -> "Changed"
        KnobSource.Card, KnobSource.Server -> null
    }

/** Whose values the ones nobody changed are, said once under them all; null when every value was changed. */
fun unchangedNote(sources: Set<KnobSource>): String? {
    val card = KnobSource.Card in sources
    val server = KnobSource.Server in sources
    return when {
        card && server -> "Values you haven't changed are the model's defaults, or llama.cpp's where it has none."
        card -> "Values you haven't changed are the model's defaults."
        server -> "Values you haven't changed are llama.cpp's defaults."
        else -> null
    }
}

/**
 * What the knob does. From llama.cpp's own description of each (tools/completion/README.md; for the presence penalty,
 * `llama_sampler_penalties_apply`: taken once from every token among the recent ones, however often it came), with its
 * tokens as words.
 */
internal val Knob.meaning: String
    get() =
        when (this) {
            Knob.Temperature -> "Higher is more random and creative; lower is more focused."
            Knob.TopP -> "Picks from the likeliest words that together reach this share of the odds."
            Knob.TopK -> "Picks from this many of the likeliest words."
            Knob.MinP -> "Leaves out words less likely than this share of the likeliest word's odds."
            Knob.PresencePenalty -> "Higher makes words used recently less likely to come up again."
        }

/** The slider's limits, as the numbers to type: "0 to 2". */
internal val Knob.limits: String get() = "${number(min)} to ${number(max)}"

/**
 * [text] as this knob's value: a number within the slider's limits, whole for Top K and with two decimals at most for
 * the rest, written with a point or a comma. Either is refused in Top K, where "1,000" would otherwise become 1.
 * Anything else is refused rather than rounded, so what is set is what was typed.
 */
internal fun Knob.typed(text: String): TypedValue {
    val written = text.trim()
    val whole = this == Knob.TopK
    val number = if (whole) written.toIntOrNull()?.toBigDecimal() else written.replace(',', '.').toBigDecimalOrNull()
    val inRange = number != null && number >= min.toBigDecimal() && number <= max.toBigDecimal()
    val decimals = number?.stripTrailingZeros()?.scale() ?: 0
    return when {
        !inRange -> {
            TypedValue.Refused("Type ${if (whole) "a whole number" else "a number"} from $limits.")
        }

        decimals > MOST_DECIMALS -> {
            TypedValue.Refused("Use $MOST_DECIMALS decimals at most.")
        }

        else -> {
            TypedValue.Number(number.toFloat())
        }
    }
}

private const val MOST_DECIMALS = 2
