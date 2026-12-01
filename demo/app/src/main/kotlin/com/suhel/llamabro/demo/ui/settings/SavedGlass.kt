package com.suhel.llamabro.demo.ui.settings

import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.suhel.llamabro.demo.designsystem.foundation.BarGlass
import com.suhel.llamabro.demo.designsystem.foundation.GlassStyle
import com.suhel.llamabro.demo.designsystem.foundation.GlassTheme
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json

/**
 * The glass a person tuned in Settings › Appearance › Glass (D152, D229), as it is saved: JSON, lengths in dp, of the
 * values that have a slider there. Everything else is [GlassTheme.Default]'s, whatever an older save has, so nothing
 * changes the glass that the page can't change back. So is a value the saved text lacks, or text that can't be read.
 */
object SavedGlass {
    private val json = Json { ignoreUnknownKeys = true }

    fun encode(glass: GlassTheme): String =
        json.encodeToString(
            Saved.serializer(),
            Saved(Style.of(glass.chip), Style.of(glass.panel), Bar.of(glass.bar), Style.of(glass.sheet)),
        )

    fun decode(text: String?): GlassTheme {
        val default = GlassTheme.Default
        val saved = text?.let(::read) ?: return default
        return default.copy(
            chip = saved.chip?.over(default.chip) ?: default.chip,
            panel = saved.panel?.over(default.panel) ?: default.panel,
            bar = saved.bar?.over(default.bar) ?: default.bar,
            sheet = saved.sheet?.over(default.sheet) ?: default.sheet,
        )
    }

    /** [text] read, or null when it can't be: not JSON, or a value of the wrong kind. */
    private fun read(text: String): Saved? =
        try {
            json.decodeFromString(Saved.serializer(), text)
        } catch (_: SerializationException) {
            null
        } catch (_: IllegalArgumentException) {
            null
        }

    @Serializable
    private data class Saved(
        val chip: Style? = null,
        val panel: Style? = null,
        val bar: Bar? = null,
        val sheet: Style? = null,
    )

    @Serializable
    private data class Style(
        val refraction: Float? = null,
        val dispersion: Float? = null,
        val blur: Float? = null,
        val veil: Float? = null,
        val bareVeil: Float? = null,
    ) {
        fun over(base: GlassStyle) =
            base.copy(
                refraction = refraction.dpOr(base.refraction),
                dispersion = dispersion ?: base.dispersion,
                blur = blur.dpOr(base.blur),
                veil = veil ?: base.veil,
                bareVeil = bareVeil ?: base.bareVeil,
            )

        companion object {
            fun of(s: GlassStyle) = Style(s.refraction.value, s.dispersion, s.blur.value, s.veil, s.bareVeil)
        }
    }

    @Serializable
    private data class Bar(
        val blur: Float? = null,
        val dispersion: Float? = null,
        val veil: Float? = null,
        val bareVeil: Float? = null,
    ) {
        fun over(base: BarGlass) =
            base.copy(
                blur = blur.dpOr(base.blur),
                dispersion = dispersion.dpOr(base.dispersion),
                veil = veil ?: base.veil,
                bareVeil = bareVeil ?: base.bareVeil,
            )

        companion object {
            fun of(b: BarGlass) = Bar(b.blur.value, b.dispersion.value, b.veil, b.bareVeil)
        }
    }

    private fun Float?.dpOr(base: Dp): Dp = this?.dp ?: base
}
