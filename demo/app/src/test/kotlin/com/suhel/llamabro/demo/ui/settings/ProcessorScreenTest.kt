package com.suhel.llamabro.demo.ui.settings

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.suhel.llamabro.DeviceKind
import com.suhel.llamabro.demo.data.ChipChoice
import com.suhel.llamabro.demo.designsystem.foundation.DemoTheme
import com.suhel.llamabro.demo.designsystem.foundation.ThemeMode
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Settings › Processor: a chip this phone lacks is off and says why, and one chosen before can be changed. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35], qualifiers = "w411dp-h891dp")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ProcessorScreenTest {
    @get:Rule val rule = createComposeRule()

    private var state by mutableStateOf(
        ProcessorState(ChipChoice.Npu, setOf(DeviceKind.Cpu), missingChipLine(DeviceKind.Npu)),
    )

    private fun show() =
        rule.setContent {
            DemoTheme(ThemeMode.Light) { ProcessorContent(state, { state = state.copy(chip = it) }, onBack = {}) }
        }

    @Test fun aMissingChipIsOffSaysWhyAndCannotBePicked() {
        state = state.copy(chip = ChipChoice.Automatic, runsOn = null)
        show()
        rule.onAllNodesWithText("Not on this phone", useUnmergedTree = true).assertCountEquals(2)
        for (chip in listOf("NPU", "GPU")) rule.onNodeWithText(chip).assertIsNotEnabled().performClick()
        rule.waitForIdle()
        assertEquals(ChipChoice.Automatic, state.chip)
        rule.onNodeWithText("CPU").assertIsEnabled()
    }

    @Test fun aMissingChipChosenBeforeStaysMarkedAndAnotherCanBePicked() {
        show()
        rule.onNodeWithText("NPU").assertIsSelected().assertIsNotEnabled()
        rule
            .onNodeWithText("This phone has no NPU, so a model runs on the fastest chip that can run it.")
            .assertExists()
        rule.onNodeWithText("CPU").performClick()
        rule.waitForIdle()
        assertEquals(ChipChoice.Cpu, state.chip)
        rule.onNodeWithText("CPU").assertIsSelected()
        rule.onNodeWithText("NPU").assertIsNotSelected()
    }

    @Test fun everyChipThisPhoneHasCanBePicked() {
        state = ProcessorState(ChipChoice.Automatic, DeviceKind.entries.toSet(), null)
        show()
        for (chip in listOf("Automatic", "NPU", "GPU", "CPU")) rule.onNodeWithText(chip).assertIsEnabled()
        rule.onAllNodesWithText("Not on this phone", useUnmergedTree = true).assertCountEquals(0)
    }
}
