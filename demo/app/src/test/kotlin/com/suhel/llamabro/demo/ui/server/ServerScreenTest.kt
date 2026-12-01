package com.suhel.llamabro.demo.ui.server

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.suhel.llamabro.demo.designsystem.foundation.DemoTheme
import com.suhel.llamabro.demo.designsystem.foundation.ThemeMode
import com.suhel.llamabro.demo.server.ServingFailure
import com.suhel.llamabro.server.PairingRequest
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** The Server page as its previews show it (docs/design/server.md §6). */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35], qualifiers = "w411dp-h891dp")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ServerScreenTest {
    @get:Rule val rule = createComposeRule()

    @Test fun approvalDialogShowsCodeAndClient() {
        val mac = PairingRequest("4821", "192.168.1.12", null)
        val answers = mutableListOf<Boolean>()
        rule.setContent {
            DemoTheme(ThemeMode.Light) {
                PairingDialog(Approval("4821", "192.168.1.12 · Mac · Chrome", mac), { answers += true }, {
                    answers += false
                })
            }
        }
        rule.onNodeWithTag("pairing_code").assertTextEquals("4821")
        rule.onNodeWithText("192.168.1.12 · Mac · Chrome", substring = true).assertExists()
        rule.onNodeWithText("Approve").performClick()
        rule.onNodeWithText("Cancel").performClick()
        assertEquals(listOf(true, false), answers)
    }

    @Test fun noQrOnTheServerPage() {
        // a laptop can't scan one: the Address section is the URLs with Copy, and nothing else
        val serving = ServerStates().values.filter { it.page is ServerPage.Serving }.toList()
        var shown by mutableStateOf(serving.first())
        rule.setContent { DemoTheme(ThemeMode.Light) { ServerContent(shown.page, ServerActions(), shown.tab, {}) } }
        serving.forEach { preview ->
            shown = preview
            rule.waitForIdle()
            rule.onNodeWithTag("server_page").assertExists()
            rule.onNodeWithTag("server_qr").assertDoesNotExist()
            rule.onNodeWithTag("server_qr_hidden").assertDoesNotExist()
            rule.onAllNodesWithText("QR", substring = true).assertCountEquals(0)
        }
    }

    private fun showServing(page: ServerPage.Serving, actions: ServerActions = ServerActions()) =
        rule.setContent { DemoTheme(ThemeMode.Light) { ServerContent(page, actions, 0, {}) } }

    private val serving: ServerPage.Serving
        get() = ServerStates().values.first { it.page is ServerPage.Serving }.page as ServerPage.Serving

    @Test fun theNewKeyIsATextActionUnderTheKey() {
        var asked = 0
        showServing(serving, ServerActions(onNewKey = { asked++ }))
        rule.onNodeWithText("A new key disconnects the computers using this one.").assertExists()
        rule.onNode(hasText("New key") and hasRole(Role.Button)).performScrollTo().performClick()
        assertEquals(1, asked)
    }

    @Test fun theHeatIsItsWord() {
        showServing(serving.copy(heat = "None"))
        inNow("Throttling", "None")
        rule.onAllNodesWithText("Heat", useUnmergedTree = true).assertCountEquals(0)
    }

    @Test fun onlyAServerNobodyAskedSaysNoRequests() {
        // a request was turned away: there have been requests, but none has a speed
        showServing(serving.copy(speed = null))
        rule.onAllNodesWithText("No requests yet", useUnmergedTree = true).assertCountEquals(0)
        rule.onAllNodesWithText("Status", useUnmergedTree = true).assertCountEquals(0)
        inNow("Last reply speed", "No speed yet")
        inNow("Active requests", "1 of 2 busy")
    }

    @Test fun beforeAnyRequestItsStatusSaysSo() {
        showServing(serving.copy(asked = false, speed = null, log = emptyList()))
        inNow("Status", "No requests yet")
        rule.onAllNodesWithText("Last reply speed", useUnmergedTree = true).assertCountEquals(0)
    }

    /** The Now group says [label] and, on the same line, [value]. */
    private fun inNow(label: String, value: String) {
        val middles =
            listOf(label, value).map {
                rule
                    .onNode(hasText(it) and hasAnyAncestor(hasTestTag("server_now")), useUnmergedTree = true)
                    .fetchSemanticsNode()
                    .boundsInRoot.center.y
            }
        assertEquals(middles.first(), middles.last(), 1f)
    }

    @Test fun aFailureSaysItsCauseAndWhatToDo() {
        var cause by mutableStateOf(ServingFailure.Other)
        rule.setContent {
            DemoTheme(ThemeMode.Light) { ServerContent(ServerPage.Failed(cause), ServerActions(), 0, {}) }
        }
        val texts =
            mapOf(
                ServingFailure.NotEnoughMemory to
                    "This model needs more memory than is free. Close other apps, or choose a smaller model.",
                ServingFailure.NotOnPhone to "This model is no longer on this phone. Choose another model.",
                ServingFailure.LoadFailed to "The model couldn't be loaded. Try again, or choose another model.",
                ServingFailure.NoPort to
                    "The phone couldn't open a connection for the server. Check its Wi-Fi, then try again.",
                ServingFailure.Other to "Something went wrong. Try again, or restart Llama Bro.",
            )
        for (each in ServingFailure.entries) {
            cause = each
            rule.waitForIdle()
            rule.onNodeWithText("Couldn't start serving. ${texts.getValue(each)}").assertExists()
            rule.onNodeWithText("Try again").assertExists()
            rule.onNodeWithText("Choose another model").assertExists()
        }
    }

    @Test fun aNewKeyIsAskedForInTheKeysRowWhichIsNoDeletion() {
        val answers = mutableListOf<String>()
        val actions = ServerActions(onKeepKey = { answers += "keep" }, onConfirmNewKey = { answers += "new" })
        rule.setContent {
            DemoTheme(ThemeMode.Light) { ServerContent(serving, actions, 0, {}, askingNewKey = true) }
        }
        val inTheKeysCard = hasAnyAncestor(hasTestTag("server_key"))
        rule.onNode(hasText(NEW_KEY_TITLE) and inTheKeysCard).assertExists()
        rule.onNodeWithContentDescription("Copy key").assertDoesNotExist()
        rule.onNode(hasText("Cancel") and inTheKeysCard).performClick()
        assertEquals(listOf("keep"), answers)
    }

    @Test fun whatThePageHasIsInACardAndWhatItLacksIsALine() {
        var shown: ServerPage by mutableStateOf(ServerPage.Starting("Qwen3.5 4B", 0.4f))
        rule.setContent { DemoTheme(ThemeMode.Light) { ServerContent(shown, ServerActions(), 0, {}) } }

        fun inACard(text: String) =
            rule
                .onNode(hasText(text) and hasAnyAncestor(hasTestTag(CARD_SURFACE)), useUnmergedTree = true)
                .assertExists()

        fun aLine(text: String) {
            val inACard = hasAnyAncestor(hasTestTag(CARD_SURFACE))
            rule.onNode(hasText(text, substring = true) and !inACard, useUnmergedTree = true).assertExists()
            rule.onNode(hasText(text, substring = true) and inACard, useUnmergedTree = true).assertDoesNotExist()
        }
        inACard("Loading Qwen3.5 4B")
        rule
            .onNode(
                hasTestTag(WAKE_HAIRLINE) and hasAnyAncestor(hasTestTag(CARD_SURFACE)),
                useUnmergedTree = true,
            ).assertExists()
        shown = ServerPage.Off(emptyList(), null, 1)
        rule.waitForIdle()
        aLine("No chat models on this phone yet.")
        shown = serving.copy(asked = false, speed = null, log = emptyList())
        rule.waitForIdle()
        aLine("No requests yet.")
    }

    private fun hasRole(role: Role) = SemanticsMatcher.expectValue(SemanticsProperties.Role, role)

    private companion object {
        // the design system's tags
        const val CARD_SURFACE = "ds_card_surface"
        const val WAKE_HAIRLINE = "ds_wake_hairline"
    }
}
