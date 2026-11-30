package com.suhel.llamabro.demo.ui.settings

import android.content.ClipData
import android.content.ClipboardManager
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.collapse
import androidx.compose.ui.semantics.expand
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.suhel.llamabro.demo.BuildConfig
import com.suhel.llamabro.demo.designsystem.components.DemoIcons
import com.suhel.llamabro.demo.designsystem.components.GroupScope
import com.suhel.llamabro.demo.designsystem.components.GroupedList
import com.suhel.llamabro.demo.designsystem.components.ListRow
import com.suhel.llamabro.demo.designsystem.components.Notice
import com.suhel.llamabro.demo.designsystem.components.SectionNote
import com.suhel.llamabro.demo.designsystem.components.SegmentedButton
import com.suhel.llamabro.demo.designsystem.components.SliderRow
import com.suhel.llamabro.demo.designsystem.components.TextAction
import com.suhel.llamabro.demo.designsystem.effects.Unfold
import com.suhel.llamabro.demo.designsystem.effects.glass.BarsVeilInstead
import com.suhel.llamabro.demo.designsystem.effects.glass.GlassFillsInstead
import com.suhel.llamabro.demo.designsystem.effects.glass.GlassPreview
import com.suhel.llamabro.demo.designsystem.foundation.BarGlass
import com.suhel.llamabro.demo.designsystem.foundation.DemoSize
import com.suhel.llamabro.demo.designsystem.foundation.DemoSpacing
import com.suhel.llamabro.demo.designsystem.foundation.GlassPress
import com.suhel.llamabro.demo.designsystem.foundation.GlassStyle
import com.suhel.llamabro.demo.designsystem.foundation.GlassTheme
import com.suhel.llamabro.demo.designsystem.foundation.GlassTier
import com.suhel.llamabro.demo.designsystem.foundation.LocalDemoColors
import com.suhel.llamabro.demo.designsystem.foundation.LocalGlass
import com.suhel.llamabro.demo.designsystem.foundation.LocalGlassTier
import com.suhel.llamabro.demo.designsystem.foundation.animationsDisabled
import com.suhel.llamabro.demo.designsystem.layout.BottomBar
import com.suhel.llamabro.demo.designsystem.layout.Section
import com.suhel.llamabro.demo.designsystem.layout.Stack
import kotlin.math.roundToInt

/**
 * Settings › Appearance › Glass (D152, D223): the app's glass, each change saved and applied across the app as a
 * slider is let go ([onChange]), so the look is tuned by eye over the sample at the bottom ([GlassPreview]). Reset
 * forgets every change ([onChange] with null). A debug build can also put the values on the clipboard, as the Kotlin
 * of [GlassTheme.Default].
 */
@Composable
fun GlassScreen(onChange: (GlassTheme?) -> Unit, onBack: () -> Unit) {
    val glass = LocalGlass.current
    val context = LocalContext.current
    val copy = {
        val clipboard = context.getSystemService(ClipboardManager::class.java)
        clipboard?.setPrimaryClip(ClipData.newPlainText("Glass", describe(glass)))
        Unit
    }
    var advanced by rememberSaveable { mutableStateOf(false) }
    GlassContent(glass, advanced, { advanced = it }, onChange, copy.takeIf { BuildConfig.DEBUG }, onBack)
}

/**
 * The page, stateless: how glass answers a finger first (D158), since the sample is there to press and drag, then what
 * shows most on each kind of glass, and the rest of the values in the [advanced] fold. Copy values is there only with
 * an [onCopy].
 */
@Composable
internal fun GlassContent(
    glass: GlassTheme,
    advanced: Boolean,
    onAdvanced: (Boolean) -> Unit,
    onChange: (GlassTheme?) -> Unit,
    onCopy: (() -> Unit)?,
    onBack: () -> Unit,
) {
    SettingsPage(
        "Glass",
        onBack,
        Modifier.testTag("glass_settings"),
        bottomBar = { BottomBar { GlassPreview() } },
    ) {
        Notice("Each change applies across the app when you let go, and is kept. Scroll to see it in the glass below.")
        if (LocalGlassTier.current == GlassTier.Light) {
            Notice(
                "This phone draws lighter glass, to keep scrolling smooth: the blur under the bars is coarser, and " +
                    "glass that isn't drawn by a bar has no blur inside.",
            )
        }
        Section(
            "When you press glass",
            action =
                TextAction("Reset") { onChange(glass.copy(press = GlassPress.Default)) }
                    .takeIf { glass.press != GlassPress.Default },
        ) {
            SectionNote(
                if (animationsDisabled()) {
                    "Animations are off on this phone, so pressed glass only lights up: it doesn't swell or move."
                } else {
                    "Press and drag the sample below: it swells, lights up under your finger and stretches after it, " +
                        "then eases back when you let go. All glass does the same."
                },
            )
            GroupedList { mainPress(glass.press) { onChange(glass.copy(press = it)) } }
        }
        for (kind in glassKinds()) {
            Section(kind.title) {
                GroupedList { mainStyle(kind.key, kind.of(glass)) { onChange(kind.with(glass, it)) } }
            }
        }
        Section(BARS) { GroupedList { mainBar(glass.bar) { onChange(glass.copy(bar = it)) } } }
        Stack(DemoSpacing.none) {
            AdvancedFold(advanced, onAdvanced)
            Unfold(Unit.takeIf { advanced }) {
                Stack(DemoSpacing.section, Modifier.padding(top = DemoSpacing.section)) {
                    AdvancedGlass(glass, onChange)
                }
            }
        }
        Section("All values") {
            GroupedList {
                if (onCopy != null) {
                    row {
                        ListRow(
                            "Copy values",
                            subtitle = "As code, to make them the app's defaults",
                            onClick = onCopy,
                        )
                    }
                }
                row { ListRow("Reset to defaults", onClick = { onChange(null) }) }
            }
        }
    }
}

/** A kind of glass with its own [GlassStyle]: its sliders' [key], its section's [title], and its place in the theme. */
private class GlassKind(
    val key: String,
    val title: String,
    val of: (GlassTheme) -> GlassStyle,
    val with: (GlassTheme, GlassStyle) -> GlassTheme,
)

private val Chips = GlassKind("chip", "Buttons and the title", { it.chip }) { theme, style -> theme.copy(chip = style) }
private val Panels =
    GlassKind("panel", "Message bar, fields and tabs", { it.panel }) { theme, style -> theme.copy(panel = style) }
private val Sheets =
    GlassKind("sheet", "Sheets that rise from the bottom", { it.sheet }) { theme, style -> theme.copy(sheet = style) }

private const val BARS = "Behind the top and bottom bars"

/**
 * The kinds this phone draws. A sheet's glass needs a lens and every pass: elsewhere the sheets are plain, and their
 * sliders change nothing.
 */
@Composable
@ReadOnlyComposable
private fun glassKinds(): List<GlassKind> =
    listOfNotNull(Chips, Panels, Sheets.takeIf { !GlassFillsInstead && LocalGlassTier.current == GlassTier.Full })

/** The row that opens and closes the rest of the values; a screen reader hears which it is. */
@Composable
private fun AdvancedFold(open: Boolean, onOpen: (Boolean) -> Unit) {
    GroupedList {
        row {
            ListRow(
                "Advanced",
                subtitle = "Edges, light and other fine detail",
                onClick = { onOpen(!open) },
                modifier =
                    Modifier.testTag("glass_advanced").semantics {
                        if (open) {
                            collapse {
                                onOpen(false)
                                true
                            }
                        } else {
                            expand {
                                onOpen(true)
                                true
                            }
                        }
                    },
                control = {
                    Icon(
                        DemoIcons.ChevronDown,
                        contentDescription = null,
                        Modifier.size(DemoSize.icon).rotate(if (open) HALF_TURN else 0f),
                        tint = LocalDemoColors.current.muted,
                    )
                },
            )
        }
    }
}

/** The fold's contents: who draws the glass on a bar, then the rest of each kind's values. */
@Composable
private fun AdvancedGlass(glass: GlassTheme, onChange: (GlassTheme?) -> Unit) {
    Section("Glass on the bars is drawn by") {
        val choices = listOf(null, false, true)
        SegmentedButton(
            listOf("Automatic", "Each piece", "The bar"),
            choices.indexOf(glass.mergedLens),
            { onChange(glass.copy(mergedLens = choices[it])) },
            Modifier.fillMaxWidth().testTag("glass_merged"),
        )
    }
    Section("When you press glass: detail") {
        GroupedList { detailPress(glass.press) { onChange(glass.copy(press = it)) } }
    }
    for (kind in glassKinds()) {
        Section("${kind.title}: detail") {
            GroupedList { detailStyle(kind.key, kind.of(glass)) { onChange(kind.with(glass, it)) } }
        }
    }
    Section("$BARS: detail") { GroupedList { detailBar(glass.bar) { onChange(glass.copy(bar = it)) } } }
}

/** What shows most on a kind of glass ([style]), its sliders keyed by [kind]. */
private fun GroupScope.mainStyle(kind: String, style: GlassStyle, onChange: (GlassStyle) -> Unit) {
    length("$kind-blur", "Blur", style.blur, MAX_BLUR) { onChange(style.copy(blur = it)) }
    share("$kind-veil", "Tint", style.veil) { onChange(style.copy(veil = it)) }
    share("$kind-dispersion", "Coloured edges", style.dispersion, MAX_SPLIT) { onChange(style.copy(dispersion = it)) }
    // the fill drawn where a lens can't be: only a phone that draws it gets its slider
    if (GlassFillsInstead) {
        share("$kind-bare", "How solid it is", style.bareVeil) {
            onChange(style.copy(bareVeil = it))
        }
    }
}

/** The rest of a kind of glass's [style]. */
private fun GroupScope.detailStyle(kind: String, style: GlassStyle, onChange: (GlassStyle) -> Unit) {
    length("$kind-bezel", "Edge width", style.bezel, MAX_EDGE) { onChange(style.copy(bezel = it)) }
    length("$kind-refraction", "Bending at the edge", style.refraction, MAX_BEND) {
        onChange(style.copy(refraction = it))
    }
    share("$kind-dome", "Domed middle", style.dome) { onChange(style.copy(dome = it)) }
    share("$kind-vibrancy", "Vibrancy", style.vibrancy) { onChange(style.copy(vibrancy = it)) }
    share("$kind-rim-light", "Light along the top edge", style.rimLight) { onChange(style.copy(rimLight = it)) }
    length("$kind-rim", "Width of that light", style.rim, MAX_RIM, step = HALF) { onChange(style.copy(rim = it)) }
}

/** What shows most of the bars' [bar] glass. */
private fun GroupScope.mainBar(bar: BarGlass, onChange: (BarGlass) -> Unit) {
    length("bar-blur", "Blur", bar.blur, MAX_BAR_BLUR) { onChange(bar.copy(blur = it)) }
    share("bar-veil", "Tint", bar.veil) { onChange(bar.copy(veil = it)) }
    length("bar-dispersion", "Coloured edges", bar.dispersion, MAX_BAR_SPLIT) { onChange(bar.copy(dispersion = it)) }
    if (BarsVeilInstead) share("bar-bare", "Tint without blur", bar.bareVeil) { onChange(bar.copy(bareVeil = it)) }
}

/** The rest of the bars' [bar] glass. */
private fun GroupScope.detailBar(bar: BarGlass, onChange: (BarGlass) -> Unit) {
    length("bar-fade", "Reach past the bar", bar.fade, MAX_FADE) { onChange(bar.copy(fade = it)) }
    share("bar-hold", "How far the blur stays full", bar.hold) { onChange(bar.copy(hold = it)) }
    share("bar-softness", "How softly the blur ends", bar.softness) { onChange(bar.copy(softness = it)) }
}

/**
 * What shows most when glass is pressed ([press], D158): the swell as the share it grows by, so 0 is none and the
 * slider's travel is all in the range worth trying.
 */
private fun GroupScope.mainPress(press: GlassPress, onChange: (GlassPress) -> Unit) {
    share("press-swell", "Swell", press.swell - 1f, MAX_SWELL) { onChange(press.copy(swell = 1f + it)) }
    share("press-light", "Light under the finger", press.light) { onChange(press.copy(light = it)) }
    share("press-stretch", "Stretch when dragged", press.stretch, MAX_STRETCH) { onChange(press.copy(stretch = it)) }
}

/** The rest of how pressed glass answers. */
private fun GroupScope.detailPress(press: GlassPress, onChange: (GlassPress) -> Unit) {
    length("press-reach", "How far the light reaches", press.reach, MAX_REACH) { onChange(press.copy(reach = it)) }
    share("press-bend", "Extra bending at the edge", press.bend, MAX_PRESS_BEND) { onChange(press.copy(bend = it)) }
    length("press-pull", "How far it follows a drag", press.pull, MAX_PULL) { onChange(press.copy(pull = it)) }
    length("press-resistance", "Stiffness when dragged", press.resistance, MAX_RESISTANCE) {
        onChange(press.copy(resistance = it))
    }
}

/** A length from 0 to [max] in steps of [step]: shown in dp, but without the unit, which says nothing to a person. */
private fun GroupScope.length(
    key: String,
    title: String,
    value: Dp,
    max: Float,
    step: Float = 1f,
    onChange: (Dp) -> Unit,
) {
    slider(key, title, value.value, max, step, ::trim) { onChange(it.dp) }
}

/** A share from 0 to [max] (1 unless said) in hundredths, shown as a percentage. */
private fun GroupScope.share(
    key: String,
    title: String,
    value: Float,
    max: Float = 1f,
    onChange: (Float) -> Unit,
) {
    slider(key, title, value, max, HUNDREDTH, { "${(it * PERCENT).roundToInt()}%" }, onChange)
}

private fun GroupScope.slider(
    key: String,
    title: String,
    value: Float,
    max: Float,
    step: Float,
    format: (Float) -> String,
    onChange: (Float) -> Unit,
) {
    row(key = key) {
        SliderRow(
            title,
            value.coerceIn(0f, max),
            format,
            0f..max,
            steps = (max / step).roundToInt() - 1,
            onValueChange = { onChange((it / step).roundToInt() * step) },
            Modifier.testTag("glass_$key"),
        )
    }
}

private fun trim(value: Float): String = if (value % 1f == 0f) value.roundToInt().toString() else value.toString()

/** The glass as the Kotlin of [GlassTheme.Default]'s values, to paste into it. */
internal fun describe(glass: GlassTheme): String {
    fun style(s: GlassStyle) =
        "GlassStyle(bezel = ${trim(s.bezel.value)}.dp, refraction = ${trim(s.refraction.value)}.dp, " +
            "dispersion = ${s.dispersion}f, blur = ${trim(s.blur.value)}.dp, veil = ${s.veil}f, " +
            "rimLight = ${s.rimLight}f, rim = ${trim(s.rim.value)}.dp, bareVeil = ${s.bareVeil}f, dome = ${s.dome}f, " +
            "vibrancy = ${s.vibrancy}f)"
    val b = glass.bar
    val p = glass.press
    return "mergedLens = ${glass.mergedLens}\n" +
        "chip = ${style(glass.chip)}\n" +
        "panel = ${style(glass.panel)}\n" +
        "sheet = ${style(glass.sheet)}\n" +
        "bar = BarGlass(blur = ${trim(b.blur.value)}.dp, dispersion = ${trim(b.dispersion.value)}.dp, " +
        "veil = ${b.veil}f, bareVeil = ${b.bareVeil}f, fade = ${trim(b.fade.value)}.dp, hold = ${b.hold}f, " +
        "softness = ${b.softness}f)\n" +
        "press = GlassPress(swell = ${p.swell}f, light = ${p.light}f, reach = ${trim(p.reach.value)}.dp, " +
        "bend = ${p.bend}f, pull = ${trim(p.pull.value)}.dp, stretch = ${p.stretch}f, " +
        "resistance = ${trim(p.resistance.value)}.dp)"
}

private const val MAX_EDGE = 24f
private const val MAX_BEND = 32f
private const val MAX_SPLIT = 2f
private const val MAX_BLUR = 32f
private const val MAX_RIM = 4f
private const val MAX_BAR_BLUR = 48f
private const val MAX_BAR_SPLIT = 20f
private const val MAX_FADE = 64f

// past a quarter, swollen glass crowds what sits beside it: it draws past its bounds (D158)
private const val MAX_SWELL = 0.25f
private const val MAX_PULL = 16f
private const val MAX_RESISTANCE = 160f
private const val MAX_STRETCH = 0.3f
private const val MAX_REACH = 96f
private const val MAX_PRESS_BEND = 2f
private const val HALF = 0.5f
private const val HALF_TURN = 180f
private const val PERCENT = 100
private const val HUNDREDTH = 0.01f
