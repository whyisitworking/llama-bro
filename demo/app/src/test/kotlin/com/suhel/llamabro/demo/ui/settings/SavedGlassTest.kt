package com.suhel.llamabro.demo.ui.settings

import androidx.compose.ui.unit.dp
import com.suhel.llamabro.demo.designsystem.foundation.GlassTheme
import org.junit.Assert.assertEquals
import org.junit.Test

/** The glass tuned in Settings › Appearance › Glass, as it is saved and read back (D152, D229). */
class SavedGlassTest {
    @Test fun aTunedGlassReadsBackAsItWasSaved() {
        val tuned =
            GlassTheme.Default.let {
                it.copy(
                    chip = it.chip.copy(bareVeil = 0.5f),
                    panel = it.panel.copy(refraction = 22.dp, dispersion = 1.2f, blur = 7.dp, veil = 0.3f),
                    bar = it.bar.copy(blur = 30.dp, dispersion = 4.dp, veil = 0.2f, bareVeil = 0.6f),
                    sheet = it.sheet.copy(veil = 0.7f, blur = 24.dp),
                )
            }
        assertEquals(tuned, SavedGlass.decode(SavedGlass.encode(tuned)))
    }

    /** A save from before D229, with values that no longer have a slider: they can't be changed back, so they go. */
    @Test fun anOlderSaveKeepsWhatHasASliderAndNothingElse() {
        val style = """{"bezel":20.0,"refraction":5.0,"dispersion":1.5,"blur":9.0,"veil":0.4,"dome":0.1,"rim":3.0}"""
        val bar = """{"blur":40.0,"dispersion":2.0,"veil":0.9,"fade":60.0,"hold":0.1,"softness":1.0}"""
        val read =
            SavedGlass.decode(
                """{"chip":$style,"bar":$bar,"mergedLens":true,"press":{"swell":1.25,"light":0.0}}""",
            )
        val default = GlassTheme.Default
        assertEquals(
            default.copy(
                chip = default.chip.copy(refraction = 5.dp, dispersion = 1.5f, blur = 9.dp, veil = 0.4f),
                bar = default.bar.copy(blur = 40.dp, dispersion = 2.dp, veil = 0.9f),
            ),
            read,
        )
    }

    @Test fun nothingSavedIsTheDefault() {
        assertEquals(GlassTheme.Default, SavedGlass.decode(null))
    }

    @Test fun aValueMissingFromTheSavedTextIsTheDefaults() {
        val read = SavedGlass.decode("""{"panel":{"refraction":20.0}}""")
        assertEquals(20.dp, read.panel.refraction)
        assertEquals(GlassTheme.Default.panel.bezel, read.panel.bezel)
        assertEquals(GlassTheme.Default.chip, read.chip)
        assertEquals(GlassTheme.Default.bar, read.bar)
    }

    @Test fun textThatCantBeReadIsTheDefault() {
        assertEquals(GlassTheme.Default, SavedGlass.decode("not json"))
        assertEquals(GlassTheme.Default, SavedGlass.decode("""{"chip":{"blur":"wide"}}"""))
    }
}
