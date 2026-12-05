package com.suhel.llamabro.demo.ui.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.unit.Density
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.github.takahirom.roborazzi.captureRoboImage
import com.suhel.llamabro.demo.chat.SamplingLayers
import com.suhel.llamabro.demo.data.settings.Knob
import com.suhel.llamabro.demo.data.settings.Knobs
import com.suhel.llamabro.demo.designsystem.components.SheetFrame
import com.suhel.llamabro.demo.designsystem.foundation.DemoTheme
import com.suhel.llamabro.demo.designsystem.foundation.GlassTheme
import com.suhel.llamabro.demo.designsystem.foundation.LocalDemoColors
import com.suhel.llamabro.demo.designsystem.foundation.ThemeMode
import com.suhel.llamabro.demo.designsystem.layout.gutterPadding
import com.suhel.llamabro.demo.models.Catalog
import com.suhel.llamabro.demo.text.asUiText
import com.suhel.llamabro.demo.ui.chat.ChatSamplingContent
import com.suhel.llamabro.demo.ui.server.Docked
import com.suhel.llamabro.demo.ui.server.DockedContent
import com.suhel.llamabro.demo.ui.server.ServerActions
import com.suhel.llamabro.demo.ui.server.ServerContent
import com.suhel.llamabro.demo.ui.server.ServerStates
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * The Settings and Server pages that hold the most, in light and dark: one golden each in `src/test/snapshots`, as the
 * Library page's are (D219).
 */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w360dp-h900dp-xhdpi")
class SettingsScreenshotsTest {
    @get:Rule
    val rule = createComposeRule()

    private val layers =
        SamplingLayers(
            Catalog.byRepo("unsloth/Qwen3.5-0.8B-GGUF")?.sampling,
            Knobs.of(Knob.Temperature to 0.93f),
        )

    private val showing =
        Docked.Showing(
            true,
            "16.5",
            "1 of 2".asUiText(),
            "None".asUiText(),
            "POST /v1/messages · 200 · 12:04:51",
            "http://192.168.1.20:8080",
        )

    @Test fun home() =
        capture("Settings-Home") {
            SettingsHome(HomeStates().values.last().state, onBack = {}, onOpen = {}, routes = PreviewRoutes)
        }

    @Test fun processor() =
        capture("Settings-Processor") {
            val missing = ProcessorStates().values.first { it.name == "A phone with no NPU" }
            ProcessorContent(missing.state, onChip = {}, onBack = {})
        }

    @Test
    @Config(sdk = [35], qualifiers = "w360dp-h1400dp-xhdpi")
    fun sampling() = capture("Settings-Sampling", typed = "2.5") { Sampling() }

    @Test
    @Config(sdk = [35], qualifiers = "w360dp-h2600dp-xhdpi")
    fun samplingLargeFont() = capture("Settings-Sampling-LargeFont", fontScale = 2f, typed = "2.5") { Sampling() }

    @Composable
    private fun Sampling() = InferenceModelContent("Qwen3.5 0.8B", layers, { _, _ -> }, onReset = {}, onBack = {})

    @Test
    @Config(sdk = [35], qualifiers = "w360dp-h1300dp-xhdpi")
    fun chatSampling() =
        capture("Settings-ChatSampling") {
            Column(Modifier.gutterPadding()) {
                SheetFrame {
                    val own = layers.copy(chat = Knobs.of(Knob.TopK to 33f))
                    ChatSamplingContent(own, thinks = true, onChange = { _, _ -> }, onReset = {})
                }
            }
        }

    @Test
    @Config(sdk = [35], qualifiers = "w360dp-h800dp-xhdpi")
    fun glass() =
        capture("Settings-Glass") {
            GlassContent(GlassTheme.Default, GlassKind.Buttons, {}, onChange = {}, onBack = {})
        }

    @Test
    @Config(sdk = [35], qualifiers = "w360dp-h800dp-xhdpi")
    fun glassBars() =
        capture("Settings-Glass-Bars") {
            GlassContent(GlassTheme.Default, GlassKind.Bars, {}, onChange = {}, onBack = {})
        }

    @Test fun defaultModel() = defaultModel("Settings-DefaultModel", "Pinned")

    @Test fun defaultModelMissing() = defaultModel("Settings-DefaultModel-Missing", "Pinned but gone")

    private fun defaultModel(name: String, state: String) =
        capture(name) {
            DefaultModelContent(
                DefaultModelStates().values.first { it.name == state }.state,
                onPin = {},
                onBack = {},
            )
        }

    @Test
    @Config(sdk = [35], qualifiers = "w360dp-h3000dp-xhdpi")
    fun licenceLargeFont() =
        capture("Settings-Licence-LargeFont", fontScale = 2f) {
            SheetFrame {
                LicenceContent(
                    Licence.CommonMark,
                    licenceText(LocalResources.current, Licence.CommonMark),
                )
            }
        }

    @Test
    @Config(sdk = [35], qualifiers = "w360dp-h1300dp-xhdpi")
    fun voice() =
        capture("Settings-Voice") {
            VoiceContent(VoiceSettingsStates().values.first(), onVoice = {}, onCaption = {}, onBack = {})
        }

    @Test fun token() = capture("Settings-Token") { Token(removing = false) }

    @Test fun removingTheToken() = capture("Settings-Token-Removing") { Token(removing = true) }

    @Test fun aTokenThatCouldntBeSaved() =
        capture("Settings-Token-NotSaved") { Token(removing = false, "hf_abc123", TokenFailure.Save) }

    @Test fun aTokenThatCouldntBeRemoved() =
        capture("Settings-Token-NotRemoved") { Token(removing = false, failure = TokenFailure.Remove) }

    @Test
    @Config(sdk = [35], qualifiers = "w360dp-h1300dp-xhdpi")
    fun removingTheTokenLargeFont() =
        capture("Settings-LargeFont-Token-Removing", fontScale = 2f) { Token(removing = true) }

    @Composable
    private fun Token(removing: Boolean, text: String = "", failure: TokenFailure? = null) =
        TokenContent(
            hasToken = failure != TokenFailure.Save,
            text = text,
            onText = {},
            onSave = {},
            removing = removing,
            onAskRemove = {},
            onRemove = {},
            onGetToken = {},
            onBack = {},
            failure = failure,
        )

    @Test fun appearance() =
        capture("Settings-Appearance") {
            val p = AppearanceStates().values.first()
            AppearanceContent(p.layout, p.theme, onLayout = {}, onTheme = {}, onBack = {}, onGlass = {})
        }

    @Test
    @Config(sdk = [35], qualifiers = "w360dp-h1800dp-xhdpi")
    fun server() =
        capture("Server-Serving") {
            ServerContent(ServerStates().values.first { it.name == "Serving, key masked" }.page, ServerActions(), 0, {})
        }

    @Test
    @Config(sdk = [35], qualifiers = "w360dp-h2200dp-xhdpi")
    fun serverLargeFont() =
        capture("Server-LargeFont-Serving", fontScale = 2f) {
            ServerContent(ServerStates().values.first { it.name == "Serving, key masked" }.page, ServerActions(), 0, {})
        }

    @Test
    @Config(sdk = [35], qualifiers = "w360dp-h1800dp-xhdpi")
    fun serverOffWithAKeyNotSaved() =
        capture("Server-Off-KeyNotSaved") {
            ServerContent(ServerStates().values.first { it.name == "Off, key not saved" }.page, ServerActions(), 0, {})
        }

    @Test
    @Config(sdk = [35], qualifiers = "w360dp-h1800dp-xhdpi")
    fun about() = capture("Settings-About") { AboutContent("2.2.0-alpha", onLicence = {}, onBack = {}) }

    @Test
    @Config(sdk = [35], qualifiers = "w360dp-h1800dp-xhdpi")
    fun inferenceWithNoModels() =
        capture("Settings-Inference-NoModels") {
            InferenceContent(
                InferenceStates().values.first { it.name == "32k, no limit, no models yet" }.state,
                onContext = {},
                onLength = {},
                onOpen = {},
                onBack = {},
                onGetModels = {},
            )
        }

    @Test fun serverOffWithNoModels() =
        capture("Server-Off-NoModels") {
            ServerContent(ServerStates().values.first { it.name == "Off, no models" }.page, ServerActions(), 0, {})
        }

    @Test
    @Config(sdk = [35], qualifiers = "w360dp-h780dp-port-xhdpi")
    fun dockedNoSpeed() =
        capture("Docked-NoSpeed") {
            DockedContent(showing.copy(speed = null, last = "/v1/models · 401 · 12:04:51"), onBack = {})
        }

    @Test
    @Config(sdk = [35], qualifiers = "w360dp-h780dp-port-xhdpi")
    fun dockedTall() = capture("Docked-Tall") { DockedContent(showing, onBack = {}) }

    @Test
    @Config(sdk = [35], qualifiers = "w780dp-h360dp-land-xhdpi")
    fun dockedWide() = capture("Docked-Wide") { DockedContent(showing, onBack = {}) }

    @Test
    @Config(sdk = [35], qualifiers = "w360dp-h780dp-port-xhdpi")
    fun dockedNoRequests() =
        capture(
            "Docked-NoRequests",
        ) {
            DockedContent(
                showing.copy(asked = false, speed = null, busy = "0 of 2".asUiText(), last = null),
                onBack = {},
            )
        }

    @Test
    @Config(sdk = [35], qualifiers = "w360dp-h780dp-port-xhdpi")
    fun dockedLargeFont() =
        capture("Docked-LargeFont", fontScale = 2f) {
            DockedContent(showing.copy(speed = "1024.5", heat = "Emergency".asUiText()), onBack = {})
        }

    @Test
    @Config(sdk = [35], qualifiers = "w780dp-h360dp-land-xhdpi")
    fun dockedWideLargeFont() =
        capture("Docked-LargeFont-Wide", fontScale = 2f) {
            DockedContent(showing.copy(speed = "1024.5", heat = "Emergency".asUiText()), onBack = {})
        }

    /** Draws [content] in light and dark; with [typed], Temperature's field is open with that in it. */
    private fun capture(name: String, fontScale: Float = 1f, typed: String? = null, content: @Composable () -> Unit) {
        var mode by mutableStateOf(ThemeMode.Light)
        rule.setContent {
            val density = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(density.density, fontScale)) {
                DemoTheme(mode) {
                    Box(Modifier.fillMaxSize().background(LocalDemoColors.current.canvas)) { content() }
                }
            }
        }
        if (typed != null) {
            // by its action, not a touch: a touch leaves a ripple, whose sparkles differ from run to run
            rule
                .onNodeWithContentDescription("Temperature, 0.93")
                .performSemanticsAction(SemanticsActions.OnClick)
            rule.onNode(hasSetTextAction()).performTextInput(typed)
            // the cursor blinks while the field has focus: each picture is taken at a fixed moment
            rule.mainClock.autoAdvance = false
        }
        for (each in listOf(ThemeMode.Light, ThemeMode.Dark)) {
            mode = each
            rule.mainClock.advanceTimeBy(SETTLE_MILLIS)
            rule.onRoot().captureRoboImage("src/test/snapshots/$name-${each.name.lowercase()}.png")
        }
        rule.mainClock.autoAdvance = true
    }

    private companion object {
        /** Long enough for the theme's change to be drawn. */
        const val SETTLE_MILLIS = 1_000L
    }
}
