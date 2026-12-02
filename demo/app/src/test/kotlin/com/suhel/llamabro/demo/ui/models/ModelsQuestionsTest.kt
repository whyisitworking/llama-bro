package com.suhel.llamabro.demo.ui.models

import androidx.activity.ComponentActivity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.input.InputModeManager
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.viewModelScope
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.suhel.llamabro.DeviceKind
import com.suhel.llamabro.demo.designsystem.foundation.DemoTheme
import com.suhel.llamabro.demo.designsystem.foundation.ThemeMode
import com.suhel.llamabro.demo.designsystem.patterns.models.DownloadStage
import com.suhel.llamabro.demo.models.Catalog
import com.suhel.llamabro.demo.models.DeviceFacts
import com.suhel.llamabro.demo.models.DownloadFailure
import com.suhel.llamabro.demo.models.DownloadStatus
import com.suhel.llamabro.demo.models.LibraryModel
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.flowOf
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import java.time.ZoneOffset
import kotlin.coroutines.EmptyCoroutineContext

/**
 * A question is asked in its row, on the page with its own view model: it never takes its row away or is left behind
 * when the row goes (docs/design/design-system.md, rule 18).
 */
@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "w411dp-h891dp")
class ModelsQuestionsTest {
    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    private val deep = Catalog.suggested[2].key
    private val swift = Catalog.suggested[0].key
    private val models =
        FakeModelLibrary().apply {
            shelf.value = listOf(LibraryModel(swift, "Qwen3.5 0.8B", 700_000_000, null, isDefault = true))
        }
    private val vm by lazy {
        ModelsViewModel(
            hub = FakeHubSearch(),
            models = models,
            facts = { DeviceFacts(budgetBytes = 8L shl 30, chip = DeviceKind.Gpu) },
            freeBytes = { 120_000_000_000L },
            firstRunSeen = flowOf(true),
            clock = { 0L },
            zone = ZoneOffset.UTC,
            io = EmptyCoroutineContext,
            savedState = SavedStateHandle(),
        )
    }

    @After fun stop() = vm.viewModelScope.cancel()

    /** The person's last input: their finger, or a keyboard. */
    private class Input(override val inputMode: InputMode) : InputModeManager {
        override fun requestInputMode(inputMode: InputMode) = inputMode == this.inputMode
    }

    private fun show(input: InputMode) {
        models.queue.value = listOf(deep)
        models.status(deep).value =
            DownloadStatus.Failed(
                DownloadFailure(DownloadFailure.Kind.Network, retryable = true),
                1_000_000,
                3_400_000_000,
            )
        rule.setContent {
            CompositionLocalProvider(LocalInputModeManager provides Input(input)) {
                DemoTheme(ThemeMode.Light) { ModelsHost(vm, onBack = {}) }
            }
        }
        waitFor { rule.onAllNodesWithText("Qwen3.5 0.8B", substring = true).fetchSemanticsNodes().isNotEmpty() }
    }

    private fun waitFor(condition: () -> Boolean) = rule.waitUntil(WAIT_MILLIS, condition)

    private fun field() = rule.onNode(hasSetTextAction() and hasAnyAncestor(hasTestTag(MODELS_SEARCH)))

    private fun asks() = rule.onAllNodesWithText(QUESTION).fetchSemanticsNodes().isNotEmpty()

    /** The empty search, and the ✕ of the stopped download it lists. */
    private fun askInAnEmptySearch() {
        field().performClick()
        val cross =
            hasContentDescription("Cancel", substring = true) or hasContentDescription("Remove", substring = true)
        val inRow = cross and hasAnyAncestor(hasTestTag("download_row"))
        waitFor { rule.onAllNodes(inRow).fetchSemanticsNodes().isNotEmpty() }
        rule.onNode(inRow).performClick()
        rule.waitForIdle()
        assertNotNull("it asks", vm.downloads.question.value)
    }

    private fun aQuestionInAnEmptySearchIsSeenAndAnswered(input: InputMode) {
        show(input)
        askInAnEmptySearch()
        assertTrue("its row is still listed, and asks", asks())
        assertTrue(vm.searching.value)
        rule.onNodeWithText("Cancel").performClick()
        rule.waitForIdle()
        assertNull(vm.downloads.question.value)
        assertTrue(models.cancelled.isEmpty())
        // and search opens again, and takes words
        field().performClick()
        rule.waitForIdle()
        assertTrue(vm.searching.value)
        field().assertIsFocused()
        field().performTextInput("qwen")
        assertEquals("qwen", vm.query.value)
    }

    @Test fun byTouch() = aQuestionInAnEmptySearchIsSeenAndAnswered(InputMode.Touch)

    @Test fun byKeyboard() = aQuestionInAnEmptySearchIsSeenAndAnswered(InputMode.Keyboard)

    @Test fun leavingSearchAnswersItsQuestionWithNo() {
        show(InputMode.Touch)
        askInAnEmptySearch()
        rule.runOnUiThread { vm.leaveSearch() }
        rule.waitForIdle()
        assertNull(vm.downloads.question.value)
        assertTrue(models.cancelled.isEmpty())
    }

    @Test fun anotherQueryAnswersItsQuestionsWithNo() {
        show(InputMode.Touch)
        askInAnEmptySearch()
        rule.runOnUiThread { vm.setQuery("gemma") }
        rule.waitForIdle()
        assertNull("a download's", vm.downloads.question.value)
        rule.runOnUiThread {
            vm.removal.ask(models.shelf.value!!.single())
            vm.setQuery("llama")
        }
        rule.waitForIdle()
        assertNull("a removal's", vm.removal.question.value)
    }

    /** Left behind, it would be asked again once the model is got again. */
    @Test fun aRemovalsQuestionGoesWithItsModel() {
        show(InputMode.Touch)
        val here = models.shelf.value!!.single()
        rule.runOnUiThread { vm.removal.ask(here) }
        rule.waitForIdle()
        assertNotNull(vm.removal.question.value)
        models.shelf.value = emptyList()
        waitFor { vm.removal.question.value == null }
        models.shelf.value = listOf(here)
        rule.waitForIdle()
        assertNull(vm.removal.question.value)
    }

    /** A row says what Downloads says of a download the worker tries again by itself. */
    @Test fun aRowsDownloadThatIsTriedAgainIsNotAStoppedOne() {
        models.running.value = deep
        show(InputMode.Touch)
        val stage = {
            vm
                .state(ModelEntry.downloading(deep, null), vm.viewModelScope)
                .value
                ?.download
                ?.stage
        }
        assertEquals("from the first frame", DownloadStage.Downloading, stage())
        rule.waitForIdle()
        assertEquals(DownloadStage.Downloading, stage())
        field().performClick()
        waitFor { rule.onAllNodesWithText("Downloading\u00A0· Q4_K_M").fetchSemanticsNodes().isNotEmpty() }
    }

    private companion object {
        const val WAIT_MILLIS = 5_000L
        const val QUESTION = "Remove this download?"
    }
}
