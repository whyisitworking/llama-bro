package com.suhel.llamabro.demo.ui.settings

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.suhel.llamabro.demo.R
import com.suhel.llamabro.demo.designsystem.components.GroupedList
import com.suhel.llamabro.demo.designsystem.components.PageIntro
import com.suhel.llamabro.demo.designsystem.components.SegmentedButton
import com.suhel.llamabro.demo.designsystem.components.SliderRow
import com.suhel.llamabro.demo.designsystem.components.TextAction
import com.suhel.llamabro.demo.designsystem.effects.glass.BarsVeilInstead
import com.suhel.llamabro.demo.designsystem.effects.glass.GlassBackground
import com.suhel.llamabro.demo.designsystem.effects.glass.GlassFillsInstead
import com.suhel.llamabro.demo.designsystem.effects.glass.GlassPreview
import com.suhel.llamabro.demo.designsystem.effects.glass.SheetsAreGlass
import com.suhel.llamabro.demo.designsystem.foundation.BarGlass
import com.suhel.llamabro.demo.designsystem.foundation.GlassStyle
import com.suhel.llamabro.demo.designsystem.foundation.GlassTheme
import com.suhel.llamabro.demo.designsystem.foundation.GlassTier
import com.suhel.llamabro.demo.designsystem.foundation.LocalGlass
import com.suhel.llamabro.demo.designsystem.foundation.LocalGlassTier
import com.suhel.llamabro.demo.designsystem.layout.BottomBar
import com.suhel.llamabro.demo.designsystem.layout.Section
import kotlin.math.roundToInt

/**
 * Settings › Appearance › Glass (D152, D229): each kind of the app's glass on a tab of its own, its changes saved and
 * applied across the app as a slider is let go ([onChange]), so the look is tuned by eye over the sample at the bottom
 * ([GlassPreview]). Null forgets every change: the glass is then the app's own, whatever that becomes.
 */
@Composable
fun GlassScreen(onChange: (GlassTheme?) -> Unit, onBack: () -> Unit) {
    var kind by rememberSaveable { mutableStateOf(GlassKind.Buttons) }
    GlassContent(LocalGlass.current, kind, { kind = it }, onChange, onBack)
}

/**
 * The page, stateless: the kinds' tabs, the sliders of the chosen [kind] and their reset, and what scrolls under the
 * sample.
 */
@Composable
internal fun GlassContent(
    glass: GlassTheme,
    kind: GlassKind,
    onKind: (GlassKind) -> Unit,
    onChange: (GlassTheme?) -> Unit,
    onBack: () -> Unit,
) {
    val change = { changed: GlassTheme -> onChange(changed.takeIf { it != GlassTheme.Default }) }
    SettingsPage(
        stringResource(R.string.common_glass),
        onBack,
        Modifier.testTag("glass_settings"),
        bottomBar = { BottomBar { GlassPreview() } },
    ) {
        PageIntro(
            stringResource(R.string.settings_glass_intro),
            detail =
                stringResource(
                    R.string.settings_glass_lighter,
                ).takeIf { LocalGlassTier.current == GlassTier.Light },
        )
        val kinds = glassKinds()
        SegmentedButton(
            kinds.map { stringResource(it.tab) },
            kinds.indexOf(kind),
            { onKind(kinds[it]) },
            Modifier.fillMaxWidth().testTag("glass_kinds"),
        )
        Section(
            stringResource(kind.title),
            action = TextAction(stringResource(R.string.common_reset)) { change(kind.reset(glass)) },
            canAct = kind.reset(glass) != glass,
        ) {
            // each kind's sliders are its own: one held as it lands isn't carried to the next tab's
            key(kind) {
                GroupedList {
                    for (knob in kind.knobs(glass)) {
                        row(key = knob.key) { GlassSlider(knob) { value -> change(knob.set(value)) } }
                    }
                }
            }
        }
        // the page is otherwise too short for anything to be under the sample
        Section(stringResource(R.string.settings_behind_the_glass)) { GlassBackground() }
    }
}

/** A kind of the app's glass: its [tab], and the [title] of its sliders, which says where it is. */
internal enum class GlassKind(
    @param:StringRes val tab: Int,
    @param:StringRes val title: Int,
) {
    Buttons(R.string.settings_glass_buttons, R.string.settings_glass_buttons_title),
    Fields(R.string.settings_glass_fields, R.string.settings_glass_fields_title),
    Sheets(R.string.settings_glass_sheets, R.string.settings_glass_sheets_title),
    Bars(R.string.settings_glass_bars, R.string.settings_glass_bars_title),
    ;

    /** [glass] with this kind as the app has it. */
    fun reset(glass: GlassTheme): GlassTheme =
        when (this) {
            Buttons -> glass.copy(chip = GlassTheme.Default.chip)
            Fields -> glass.copy(panel = GlassTheme.Default.panel)
            Sheets -> glass.copy(sheet = GlassTheme.Default.sheet)
            Bars -> glass.copy(bar = GlassTheme.Default.bar)
        }

    /**
     * Its values, those this phone draws ([fills] for a fill in place of a lens, [veils] for bars with no blur), in the
     * same order in every kind: the one the bars lack is the last.
     */
    fun knobs(
        glass: GlassTheme,
        fills: Boolean = GlassFillsInstead,
        veils: Boolean = BarsVeilInstead,
    ): List<GlassKnob> =
        when (this) {
            Buttons -> styleKnobs("chip", glass.chip, fills) { glass.copy(chip = it) }
            Fields -> styleKnobs("panel", glass.panel, fills) { glass.copy(panel = it) }
            Sheets -> styleKnobs("sheet", glass.sheet, fills) { glass.copy(sheet = it) }
            Bars -> barKnobs(glass.bar, fills, veils) { glass.copy(bar = it) }
        }
}

/**
 * A value of one kind of glass: its [value] from 0 to [max] in steps of [step], shown as a share of [max], and the
 * glass with another one ([set]).
 */
internal class GlassKnob(
    val key: String,
    @param:StringRes val title: Int,
    @param:StringRes val detail: Int,
    val value: Float,
    val max: Float,
    val step: Float,
    val set: (Float) -> GlassTheme,
)

/** The kinds this phone draws: where a sheet is plain, its sliders would change nothing. */
@Composable
@ReadOnlyComposable
private fun glassKinds(): List<GlassKind> {
    val sheets = SheetsAreGlass
    return GlassKind.entries.filter { it != GlassKind.Sheets || sheets }
}

private fun styleKnobs(
    kind: String,
    style: GlassStyle,
    fills: Boolean,
    with: (GlassStyle) -> GlassTheme,
): List<GlassKnob> =
    // a fill is drawn where a lens can't be, and only how solid it is shows
    if (fills) {
        listOf(tint("$kind-bare", style.bareVeil) { with(style.copy(bareVeil = it)) })
    } else {
        listOf(
            blur("$kind-blur", style.blur.value, MAX_BLUR) { with(style.copy(blur = it.dp)) },
            tint("$kind-veil", style.veil) { with(style.copy(veil = it)) },
            split("$kind-dispersion", style.dispersion, MAX_SPLIT, HUNDREDTH) { with(style.copy(dispersion = it)) },
            GlassKnob(
                "$kind-refraction",
                R.string.settings_glass_refraction,
                R.string.settings_glass_refraction_about,
                style.refraction.value,
                MAX_BEND,
                step = 1f,
            ) { with(style.copy(refraction = it.dp)) },
        )
    }

/** A bar's: before Android 13 its blur can't split colours, and before Android 12 there is none. */
private fun barKnobs(bar: BarGlass, fills: Boolean, veils: Boolean, with: (BarGlass) -> GlassTheme): List<GlassKnob> =
    if (veils) {
        listOf(tint("bar-bare", bar.bareVeil) { with(bar.copy(bareVeil = it)) })
    } else {
        listOfNotNull(
            blur("bar-blur", bar.blur.value, MAX_BAR_BLUR) { with(bar.copy(blur = it.dp)) },
            tint("bar-veil", bar.veil) { with(bar.copy(veil = it)) },
            split("bar-dispersion", bar.dispersion.value, MAX_BAR_SPLIT, 1f) { with(bar.copy(dispersion = it.dp)) }
                .takeUnless { fills },
        )
    }

private fun blur(key: String, value: Float, max: Float, set: (Float) -> GlassTheme) =
    GlassKnob(key, R.string.settings_glass_blur, R.string.settings_glass_blur_about, value, max, step = 1f, set)

private fun tint(key: String, value: Float, set: (Float) -> GlassTheme) =
    GlassKnob(
        key,
        R.string.settings_glass_tint,
        R.string.settings_glass_tint_about,
        value,
        max = 1f,
        step = HUNDREDTH,
        set,
    )

private fun split(
    key: String,
    value: Float,
    max: Float,
    step: Float,
    set: (Float) -> GlassTheme,
) = GlassKnob(key, R.string.settings_glass_split, R.string.settings_glass_split_about, value, max, step, set)

@Composable
private fun GlassSlider(knob: GlassKnob, onChange: (Float) -> Unit) {
    SliderRow(
        stringResource(knob.title),
        knob.value.coerceIn(0f, knob.max),
        { "${(it / knob.max * PERCENT).roundToInt()}%" },
        0f..knob.max,
        steps = (knob.max / knob.step).roundToInt() - 1,
        onValueChange = { onChange((it / knob.step).roundToInt() * knob.step) },
        Modifier.testTag("glass_${knob.key}"),
        detail = stringResource(knob.detail),
    )
}

private const val MAX_BEND = 32f
private const val MAX_SPLIT = 2f
private const val MAX_BLUR = 32f
private const val MAX_BAR_BLUR = 48f
private const val MAX_BAR_SPLIT = 20f
private const val PERCENT = 100
private const val HUNDREDTH = 0.01f
