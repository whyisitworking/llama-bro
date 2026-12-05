package com.suhel.llamabro.demo.ui.settings

import androidx.compose.runtime.Composable
import androidx.compose.ui.tooling.preview.PreviewParameter
import androidx.compose.ui.tooling.preview.PreviewParameterProvider
import com.suhel.llamabro.DeviceKind
import com.suhel.llamabro.demo.R
import com.suhel.llamabro.demo.chat.InMemory
import com.suhel.llamabro.demo.chat.SamplingLayers
import com.suhel.llamabro.demo.data.AppLayout
import com.suhel.llamabro.demo.data.AppSettings
import com.suhel.llamabro.demo.data.ChipChoice
import com.suhel.llamabro.demo.data.ContextChoice
import com.suhel.llamabro.demo.data.KeepLoaded
import com.suhel.llamabro.demo.data.ReplyLength
import com.suhel.llamabro.demo.data.settings.Knob
import com.suhel.llamabro.demo.data.settings.Knobs
import com.suhel.llamabro.demo.designsystem.foundation.ThemeMode
import com.suhel.llamabro.demo.models.Catalog
import com.suhel.llamabro.demo.models.LibraryModel
import com.suhel.llamabro.demo.runtime.ChipFallback
import com.suhel.llamabro.demo.runtime.fallbackWhy
import com.suhel.llamabro.demo.runtime.label
import com.suhel.llamabro.demo.text.asUiText
import com.suhel.llamabro.demo.text.uiText
import com.suhel.llamabro.demo.ui.preview.DemoScreenPreviews
import com.suhel.llamabro.demo.ui.preview.PreviewFrame
import com.suhel.llamabro.hub.HfModel

// Previews of the settings pages, each in the states a user can find it in.

internal data class HomePreview(val name: String, val state: SettingsHomeState) {
    override fun toString() = name
}

internal class HomeStates : PreviewParameterProvider<HomePreview> {
    private val npu =
        AppSettings(chip = ChipChoice.Npu, defaultModel = "someone/A-Long-Model-Name-12B-it-GGUF:Q4_K_M")
    override val values =
        sequenceOf(
            HomePreview("Not read yet", SettingsHomeState()),
            HomePreview("A fresh install", SettingsHomeState.of(AppSettings(), emptyList(), ALL_CHIPS, false)),
            HomePreview("Chosen but gone", SettingsHomeState.of(npu, emptyList(), setOf(DeviceKind.Cpu), true)),
        )
}

private val ALL_CHIPS = DeviceKind.entries.toSet()

internal val PreviewRoutes = SettingsRoutes("a", "b", "c", "d", "e", "f", "g", "h", "i")

@DemoScreenPreviews
@Composable
internal fun SettingsHomePreview(
    @PreviewParameter(HomeStates::class) p: HomePreview,
) {
    PreviewFrame { SettingsHome(p.state, onBack = {}, onOpen = {}, routes = PreviewRoutes) }
}

internal data class AppearancePreview(val name: String, val layout: AppLayout, val theme: ThemeMode) {
    override fun toString() = name
}

internal class AppearanceStates : PreviewParameterProvider<AppearancePreview> {
    override val values =
        sequenceOf(
            AppearancePreview("Sidebar, system theme", AppLayout.Sidebar, ThemeMode.System),
            AppearancePreview("Chat list, dark theme", AppLayout.ChatList, ThemeMode.Dark),
        )
}

@DemoScreenPreviews
@Composable
internal fun AppearanceContentPreview(
    @PreviewParameter(AppearanceStates::class) p: AppearancePreview,
) {
    PreviewFrame { AppearanceContent(p.layout, p.theme, onLayout = {}, onTheme = {}, onBack = {}, onGlass = {}) }
}

internal class InstructionsStates : PreviewParameterProvider<Pair<String, String>> {
    override val values =
        sequenceOf(
            "" to "",
            "I'm a product designer in Lisbon. I prefer metric units." to "Short and plain, no lists unless I ask.",
        )
}

@DemoScreenPreviews
@Composable
internal fun InstructionsContentPreview(
    @PreviewParameter(InstructionsStates::class) p: Pair<String, String>,
) {
    PreviewFrame {
        InstructionsContent(p.first, p.second, onAbout = {
        }, onStyle = {}, changed = p.first.isNotEmpty(), onSave = {}, onBack = {})
    }
}

internal val DefaultModelPreviewModels =
    listOf(
        LibraryModel(HfModel.parse("unsloth/Qwen3.5-0.8B-GGUF:Q4_K_M"), "Qwen3.5 0.8B", 739_863_648, 0, false),
        LibraryModel(
            HfModel.parse("unsloth/gemma-3-4b-it-qat-GGUF:Q4_K_M"),
            "Gemma 3 4B",
            3_341_145_472,
            0,
            true,
        ),
    )

internal data class DefaultModelPreview(val name: String, val pinned: String?) {
    val state get() = DefaultModelState(pinned, DefaultModelPreviewModels)

    override fun toString() = name
}

internal class DefaultModelStates : PreviewParameterProvider<DefaultModelPreview> {
    override val values =
        sequenceOf(
            DefaultModelPreview("Last used", null),
            DefaultModelPreview("Pinned", DefaultModelPreviewModels[1].key.toString()),
            DefaultModelPreview("Pinned but gone", "unsloth/Qwen3.5-4B-GGUF:Q4_K_M"),
        )
}

@DemoScreenPreviews
@Composable
internal fun DefaultModelContentPreview(
    @PreviewParameter(DefaultModelStates::class) p: DefaultModelPreview,
) {
    PreviewFrame { DefaultModelContent(p.state, onPin = {}, onBack = {}) }
}

internal data class TokenPreview(
    val name: String,
    val hasToken: Boolean,
    val text: String,
    val removing: Boolean = false,
    val failure: TokenFailure? = null,
) {
    override fun toString() = name
}

internal class TokenStates : PreviewParameterProvider<TokenPreview> {
    override val values =
        sequenceOf(
            TokenPreview("No token", hasToken = false, text = ""),
            TokenPreview("Typing a token", hasToken = false, text = "hf_abc123"),
            TokenPreview("A token is saved", hasToken = true, text = ""),
            TokenPreview("Removing the token", hasToken = true, text = "", removing = true),
            TokenPreview(
                "The token couldn't be saved",
                hasToken = false,
                text = "hf_abc123",
                failure = TokenFailure.Save,
            ),
            TokenPreview("The token couldn't be removed", hasToken = true, text = "", failure = TokenFailure.Remove),
        )
}

@DemoScreenPreviews
@Composable
internal fun TokenContentPreview(
    @PreviewParameter(TokenStates::class) p: TokenPreview,
) {
    PreviewFrame {
        TokenContent(
            p.hasToken,
            p.text,
            onText = {},
            onSave = {},
            removing = p.removing,
            onAskRemove = {},
            onRemove = {},
            onGetToken = {},
            onBack = {},
            failure = p.failure,
        )
    }
}

@DemoScreenPreviews
@Composable
internal fun AboutPreview() {
    PreviewFrame { AboutContent("1.0", onLicence = {}, onBack = {}) }
}

internal data class MemoryPreview(val name: String, val state: MemoryState) {
    override fun toString() = name
}

internal class MemoryStates : PreviewParameterProvider<MemoryPreview> {
    private val qwen = InMemory("Qwen3.5 4B", "2.8 GB · NPU · 16k context".asUiText())
    private val idle = MemoryState(qwen, false, KeepLoaded.OneMinute)
    override val values =
        sequenceOf(
            MemoryPreview("Loaded, the default", idle),
            MemoryPreview("Writing a reply", idle.copy(replying = true, keep = KeepLoaded.FiveMinutes)),
            MemoryPreview("Nothing loaded", idle.copy(inMemory = null, keep = KeepLoaded.UntilNeeded)),
        )
}

@DemoScreenPreviews
@Composable
internal fun MemoryContentPreview(
    @PreviewParameter(MemoryStates::class) p: MemoryPreview,
) {
    PreviewFrame { MemoryContent(p.state, onUnload = {}, onKeep = {}, onBack = {}) }
}

internal data class ProcessorPreview(val name: String, val state: ProcessorState) {
    override fun toString() = name
}

internal class ProcessorStates : PreviewParameterProvider<ProcessorPreview> {
    private val idle = ProcessorState(ChipChoice.Automatic, ALL_CHIPS, runsOn = null)
    override val values =
        sequenceOf(
            ProcessorPreview("Automatic, the default", idle),
            ProcessorPreview(
                "GPU chosen, fell back to the CPU",
                idle.copy(
                    chip = ChipChoice.Gpu,
                    runsOn =
                        ChipFallback(
                            DeviceKind.Cpu,
                            DeviceKind.Gpu,
                            fallbackWhy(DeviceKind.Gpu, true, "GPU"),
                        ).line,
                ),
            ),
            ProcessorPreview(
                "A phone with no NPU",
                idle.copy(
                    chip = ChipChoice.Npu,
                    chips = setOf(DeviceKind.Gpu, DeviceKind.Cpu),
                    runsOn = missingChipLine(DeviceKind.Npu),
                ),
            ),
            ProcessorPreview(
                "CPU chosen while a reply is written",
                idle.copy(
                    chip = ChipChoice.Cpu,
                    runsOn = uiText(R.string.runs_on_moves_after_reply, DeviceKind.Cpu.label),
                ),
            ),
        )
}

@DemoScreenPreviews
@Composable
internal fun ProcessorContentPreview(
    @PreviewParameter(ProcessorStates::class) p: ProcessorPreview,
) {
    PreviewFrame { ProcessorContent(p.state, onChip = {}, onBack = {}) }
}

private val samplingRows =
    listOf(
        SamplingModelRow(HfModel.parse("unsloth/Qwen3.5-0.8B-GGUF:Q4_K_M"), "Qwen3.5 0.8B", 0),
        SamplingModelRow(HfModel.parse("unsloth/gemma-3-4b-it-qat-GGUF:Q4_K_M"), "Gemma 3 4B", 2),
    )

internal data class InferencePreview(val name: String, val state: InferenceState) {
    override fun toString() = name
}

internal class InferenceStates : PreviewParameterProvider<InferencePreview> {
    private val idle = InferenceState(ContextChoice.Automatic, null, ReplyLength.Automatic, samplingRows)
    override val values =
        sequenceOf(
            InferencePreview("Defaults, two models", idle),
            InferencePreview("Short replies", idle.copy(length = ReplyLength.Short)),
            InferencePreview(
                "8k chosen while a reply is written",
                idle.copy(
                    context = ContextChoice.UpTo8k,
                    contextLine = uiText(R.string.context_reloads_after_reply, "8k"),
                ),
            ),
            InferencePreview(
                "32k, no limit, no models yet",
                InferenceState(ContextChoice.UpTo32k, null, ReplyLength.NoLimit, emptyList()),
            ),
        )
}

@DemoScreenPreviews
@Composable
internal fun InferenceContentPreview(
    @PreviewParameter(InferenceStates::class) p: InferencePreview,
) {
    PreviewFrame {
        InferenceContent(
            p.state,
            onContext = {},
            onLength = {},
            onOpen = {},
            onBack = {},
            onGetModels = {},
        )
    }
}

internal data class SamplingPreview(val name: String, val model: String, val repo: String, val own: Knobs) {
    override fun toString() = name
}

internal class SamplingStates : PreviewParameterProvider<SamplingPreview> {
    override val values =
        sequenceOf(
            SamplingPreview("Card values, two modes", "Qwen3.5 0.8B", "unsloth/Qwen3.5-0.8B-GGUF", Knobs.None),
            SamplingPreview(
                "Changed, one mode",
                "Llama 3.2 3B",
                "unsloth/Llama-3.2-3B-Instruct-GGUF",
                Knobs.of(Knob.Temperature to 0.9f),
            ),
            SamplingPreview("Not in the catalog", "SmolLM2 1.7B", "bartowski/SmolLM2-1.7B-Instruct-GGUF", Knobs.None),
        )
}

@DemoScreenPreviews
@Composable
internal fun InferenceModelPreview(
    @PreviewParameter(SamplingStates::class) p: SamplingPreview,
) {
    val layers = SamplingLayers(Catalog.byRepo(p.repo)?.sampling, p.own)
    PreviewFrame { InferenceModelContent(p.model, layers, onChange = { _, _ -> }, onReset = {}, onBack = {}) }
}

internal class VoiceSettingsStates : PreviewParameterProvider<VoiceSettingsState> {
    override val values =
        sequenceOf(
            VoiceSettingsState(Voices, voice = null, captionYou = true, phoneLanguage = PreviewLanguage),
            VoiceSettingsState(
                Voices,
                voice = "male",
                captionYou = false,
                dictationLanguage = "en",
                phoneLanguage = PreviewLanguage,
            ),
            VoiceSettingsState(emptyList(), voice = null, captionYou = true, phoneLanguage = PreviewLanguage),
        )
}

/** The previews' phone language, so they don't follow the machine's. */
private val PreviewLanguage = PhoneLanguage("en", "English")

private val Voices = listOf("female", "male")

@DemoScreenPreviews
@Composable
internal fun VoiceSettingsPreview(
    @PreviewParameter(VoiceSettingsStates::class) state: VoiceSettingsState,
) {
    PreviewFrame { VoiceContent(state, onVoice = {}, onCaption = {}, onBack = {}) }
}
