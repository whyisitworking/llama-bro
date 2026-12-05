package com.suhel.llamabro.demo.ui.settings

import com.suhel.llamabro.DeviceKind
import com.suhel.llamabro.demo.data.AppLayout
import com.suhel.llamabro.demo.data.AppSettings
import com.suhel.llamabro.demo.data.ChipChoice
import com.suhel.llamabro.demo.data.KeepLoaded
import com.suhel.llamabro.demo.data.settings.Theme
import com.suhel.llamabro.demo.models.LibraryModel
import com.suhel.llamabro.demo.text.english
import com.suhel.llamabro.hub.HfModel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

/** The Settings page's rows say what is chosen, and only what is true, whatever has been read so far. */
class SettingsHomeStateTest {
    private val gemma = HfModel.parse("unsloth/gemma-3-4b-it-qat-GGUF:Q4_K_M")
    private val onPhone = listOf(LibraryModel(gemma, "Gemma 3 4B", 1, null, true))
    private val every = DeviceKind.entries.toSet()

    private fun home(settings: AppSettings, chips: Set<DeviceKind>? = every, token: Boolean? = false) =
        SettingsHomeState.of(settings, onPhone, chips, token).english

    /** What each row says, in English (D264). */
    private data class Rows(
        val appearance: String,
        val instructions: String,
        val defaultModel: String,
        val token: String,
        val processor: String,
        val memory: String,
    )

    private val SettingsHomeState.english
        get() =
            Rows(
                appearance.english,
                instructions.english,
                defaultModel.english,
                token.english,
                processor.english,
                memory.english,
            )

    private val aboutThePages = SettingsHomeState().english

    @Test fun beforeAnythingIsReadEachRowSaysWhatItsPageIsAbout() =
        assertEquals(SettingsHomeState(), SettingsHomeState.of(null, null, null, null))

    @Test fun whatIsReadFirstDoesNotWaitForTheRest() {
        val token = SettingsHomeState.of(null, null, null, true).english
        assertEquals(aboutThePages.copy(token = "A token is saved"), token)
        val settings = SettingsHomeState.of(AppSettings(), null, null, null).english
        assertEquals(aboutThePages.token, settings.token)
        assertEquals("Sidebar\u00A0· System", settings.appearance)
    }

    @Test fun aFreshInstallSaysItsDefaults() =
        assertEquals(
            Rows(
                appearance = "Sidebar\u00A0· System",
                instructions = "Not set",
                defaultModel = "Last used",
                token = "No token saved",
                processor = "Automatic",
                memory = "Freed a minute after you leave",
            ),
            home(AppSettings()),
        )

    @Test fun everyRowFollowsItsChoice() =
        assertEquals(
            Rows(
                appearance = "Chat list\u00A0· Dark",
                instructions = "Set",
                defaultModel = "Gemma 3 4B",
                token = "A token is saved",
                processor = "GPU",
                memory = "Kept until Android needs the memory",
            ),
            home(
                AppSettings(
                    layout = AppLayout.ChatList,
                    theme = Theme.Dark,
                    instructionsStyle = "Plain",
                    defaultModel = gemma.toString(),
                    chip = ChipChoice.Gpu,
                    keepLoaded = KeepLoaded.UntilNeeded,
                ),
                token = true,
            ),
        )

    @Test fun theInstructionsThemselvesNeverShow() {
        val state = home(AppSettings(instructionsAbout = "private about", instructionsStyle = "private style"))
        assertEquals("Set", state.instructions)
        assertFalse("private" in state.toString())
        val held = SettingsHomeState.of(AppSettings(instructionsAbout = "private"), null, null, null)
        assertFalse("private" in held.toString())
        // only whitespace is never sent, so it isn't an instruction
        assertEquals("Not set", home(AppSettings(instructionsAbout = " \n")).instructions)
    }

    @Test fun aPinnedModelThatIsGoneSaysSoOnceTheLibraryIsRead() {
        val gone = AppSettings(defaultModel = "unsloth/Qwen3.5-4B-GGUF:Q4_K_M")
        assertEquals("Qwen3.5 4B", SettingsHomeState.of(gone, null, every, false).english.defaultModel)
        assertEquals("Qwen3.5 4B\u00A0· Not on this phone", home(gone).defaultModel)
    }

    @Test fun aDamagedPinnedModelSaysWhatThePageIsAbout() {
        // a new chat has no model then, so neither a name nor "Last used" would be true
        assertEquals(aboutThePages.defaultModel, home(AppSettings(defaultModel = "not a model")).defaultModel)
    }

    @Test fun aChipThisPhoneLacksSaysSoOnceItsChipsAreRead() {
        val npu = AppSettings(chip = ChipChoice.Npu)
        assertEquals("NPU", home(npu, chips = null).processor)
        assertEquals("NPU", home(npu).processor)
        assertEquals("NPU\u00A0· Not on this phone", home(npu, chips = setOf(DeviceKind.Cpu)).processor)
        assertEquals("Automatic", home(AppSettings(), chips = setOf(DeviceKind.Cpu)).processor)
    }
}
