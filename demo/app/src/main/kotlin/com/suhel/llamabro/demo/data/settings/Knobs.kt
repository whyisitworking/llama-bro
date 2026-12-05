package com.suhel.llamabro.demo.data.settings

import androidx.annotation.StringRes
import com.suhel.llamabro.demo.R
import com.suhel.llamabro.demo.text.UiText
import com.suhel.llamabro.demo.text.asUiText
import com.suhel.llamabro.demo.text.uiText
import kotlin.math.roundToInt

/**
 * The sampling values a person can change (D60): the five a model card recommends. Each has the range and step of its
 * slider, and llama-server's own default, which applies when nothing else sets it.
 */
enum class Knob(
    @param:StringRes val label: Int,
    /** The key in the stored form; llama-server's own name. */
    val key: String,
    val min: Float,
    val max: Float,
    val step: Float,
    val serverDefault: Float,
) {
    Temperature(R.string.common_knob_temperature, "temperature", 0f, 2f, 0.05f, 0.8f),
    TopP(R.string.common_knob_top_p, "top_p", 0f, 1f, 0.05f, 0.95f),
    TopK(R.string.common_knob_top_k, "top_k", 0f, 100f, 1f, 40f),
    MinP(R.string.common_knob_min_p, "min_p", 0f, 1f, 0.01f, 0.05f),
    PresencePenalty(R.string.common_knob_presence_penalty, "presence_penalty", 0f, 2f, 0.1f, 0f),
    ;

    private companion object {
        const val HUNDREDTHS = 100f
    }

    /** How the value reads: [number], except that a Top K of 0 is "Off", as llama.cpp then keeps every word. */
    fun format(value: Float): UiText =
        if (this == TopK && value == 0f) uiText(R.string.common_off) else number(value).asUiText()

    /** The number itself, whole for Top K. A recommended value can have many decimals. */
    fun number(value: Float): String =
        if (this == TopK) {
            value.roundToInt().toString()
        } else {
            value
                .toBigDecimal()
                .stripTrailingZeros()
                .toPlainString()
        }

    /** [value] on the slider's nearest stop. */
    fun snap(value: Float): Float = exact(min + ((value - min) / step).roundToInt() * step)

    /**
     * A person's [value] as it is stored and sent: within the range, in hundredths (Top K: whole), and not necessarily
     * on one of the slider's stops, so a typed 0.93 stays 0.93. Rounding also sends 0.9 and not the 0.90000004 that
     * float steps add up to. A card's values never pass through here: they are sent as recommended (D79).
     */
    fun exact(value: Float): Float {
        val inRange = value.coerceIn(min, max)
        return if (this == TopK) inRange.roundToInt().toFloat() else (inRange * HUNDREDTHS).roundToInt() / HUNDREDTHS
    }
}

/**
 * Some knobs' values: a model card's, as recommended, or a person's changes for a model or a chat, which [with] and
 * [decode] keep within [Knob.exact]. Unset knobs are not in [values].
 */
data class Knobs(val values: Map<Knob, Float> = emptyMap()) {
    operator fun get(knob: Knob): Float? = values[knob]

    /** These with a person's change to [knob]; null takes their value away. */
    fun with(knob: Knob, value: Float?): Knobs =
        Knobs(if (value == null) values - knob else values + (knob to knob.exact(value)))

    val isEmpty: Boolean get() = values.isEmpty()

    /** The stored form, `temperature=0.7;top_k=20`, stable across app versions: knobs by llama-server's names. */
    fun encode(): String = values.entries.joinToString(";") { (k, v) -> "${k.key}=$v" }

    companion object {
        val None = Knobs()

        /** The values as given: a card's are used as recommended. */
        fun of(vararg pairs: Pair<Knob, Float>) = Knobs(pairs.toMap())

        /** Reads [encode]'s form; unknown keys and bad numbers are skipped, so an old or damaged value never fails. */
        fun decode(text: String?): Knobs =
            Knobs(
                text
                    .orEmpty()
                    .split(';')
                    .mapNotNull { part ->
                        val (key, value) = part.split('=', limit = 2).takeIf { it.size == 2 } ?: return@mapNotNull null
                        val knob = Knob.entries.firstOrNull { it.key == key } ?: return@mapNotNull null
                        value.toFloatOrNull()?.takeIf { it.isFinite() }?.let { knob to knob.exact(it) }
                    }.toMap(),
            )
    }
}

/**
 * A model card's recommended values, which can differ with thinking on and off (Qwen3.5's do). Card values the card
 * doesn't state stay unset, and llama-server's defaults apply to them.
 */
data class CardSampling(val thinking: Knobs, val answering: Knobs = thinking) {
    fun forMode(thinks: Boolean): Knobs = if (thinks) thinking else answering
}
