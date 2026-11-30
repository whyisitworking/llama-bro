package com.suhel.llamabro.demo.ui.settings

import android.app.Application
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.suhel.llamabro.demo.data.AppLayout
import com.suhel.llamabro.demo.designsystem.foundation.DemoTheme
import com.suhel.llamabro.demo.designsystem.foundation.ThemeMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/** The Settings pages: what each offers, and that what it says is true. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35], qualifiers = "w411dp-h891dp")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class SettingsPagesTest {
    @get:Rule val rule = createComposeRule()

    private fun hasRole(role: Role) = SemanticsMatcher.expectValue(SemanticsProperties.Role, role)

    private fun inACard(text: String) =
        rule.onNode(hasText(text) and hasAnyAncestor(hasTestTag("ds_card_surface")), useUnmergedTree = true)

    @Test fun theLayoutsSayWhatTheyAreAndGlassIsNamedOnce() {
        rule.setContent {
            DemoTheme(ThemeMode.Light) {
                AppearanceContent(AppLayout.Sidebar, ThemeMode.System, {}, {}, onBack = {}, onGlass = {})
            }
        }
        rule.onNodeWithText("A sidebar of chats").assertExists()
        rule.onNodeWithText("A list of chats").assertExists()
        rule.onAllNodesWithText("Like ", substring = true).assertCountEquals(0)
        rule.onAllNodesWithText("Glass", useUnmergedTree = true).assertCountEquals(1)
        inACard("Glass").assertExists()
    }

    @Test fun savingInstructionsIsOffUntilTheyChange() {
        var changed by mutableStateOf(false)
        rule.setContent {
            DemoTheme(ThemeMode.Light) {
                InstructionsContent("A", "", {}, {}, changed = changed, onSave = {}, onBack = {})
            }
        }
        rule.onNodeWithTag("instructions_save").assertIsNotEnabled()
        changed = true
        rule.onNodeWithTag("instructions_save").assertIsEnabled()
    }

    @Test fun bothCardsOfTheDefaultModelHaveALabel() {
        rule.setContent {
            DemoTheme(ThemeMode.Light) { DefaultModelContent(null, DefaultModelPreviewModels, {}, {}) }
        }
        val labels = listOf("Automatic", "On this phone").map { rule.onNodeWithText(it).fetchSemanticsNode() }
        assertTrue(labels[0].boundsInRoot.top < inACard("Last used").fetchSemanticsNode().boundsInRoot.top)
        assertTrue(labels[0].boundsInRoot.top < labels[1].boundsInRoot.top)
        // under a gigabyte, a size is in megabytes
        rule.onNodeWithText("739\u00A0MB", useUnmergedTree = true).assertExists()
    }

    @Test fun aTokenCanBeFetchedOnlyByATapAndRemoved() {
        val did = mutableListOf<String>()
        rule.setContent {
            DemoTheme(ThemeMode.Light) {
                TokenContent(
                    hasToken = true,
                    text = "",
                    onText = {},
                    onSave = {},
                    onRemove = { did += "remove" },
                    onGetToken = { did += "get" },
                    onBack = {},
                )
            }
        }
        rule.waitForIdle()
        assertEquals(emptyList<String>(), did)
        rule.onNodeWithText("Get a token on Hugging Face").performClick()
        rule.onNodeWithTag("token_remove").performClick()
        assertEquals(listOf("get", "remove"), did)
        assertEquals("https://huggingface.co/settings/tokens", TOKEN_PAGE)
    }

    @Test fun captionsAreOneSwitch() {
        var state by mutableStateOf(
            VoiceSettingsState(
                listOf("alloy"),
                null,
                captionYou = true,
                phoneLanguage = PhoneLanguage("en", "English"),
            ),
        )
        rule.setContent {
            DemoTheme(ThemeMode.Light) {
                VoiceContent(state, onVoice = {}, onCaption = { state = state.copy(captionYou = it) }, onBack = {})
            }
        }
        val captions = rule.onNode(hasText("Caption what you say") and hasRole(Role.Switch))
        captions.performScrollTo().assertIsOn().performClick()
        captions.assertIsOff()
        assertEquals(false, state.captionYou)
        rule.onAllNodesWithText("Don't caption").assertCountEquals(0)
    }

    @Test fun everyVoiceSectionIsALabelOverACard() {
        rule.setContent {
            DemoTheme(ThemeMode.Light) {
                VoiceContent(
                    VoiceSettingsState(emptyList(), null, true, null, PhoneLanguage("en", "English")),
                    onVoice = {},
                    onCaption = {},
                    onBack = {},
                )
            }
        }

        fun top(text: String) =
            rule
                .onNodeWithText(text, useUnmergedTree = true)
                .fetchSemanticsNode()
                .boundsInRoot.top
        val order =
            listOf(
                "In voice mode, a pause of about a second sends what you said, and talking over a reply stops it.",
                "Its voice",
                "No voices yet",
                "Captions",
                "Caption what you say",
                "Dictation",
            ).map(::top)
        assertEquals(order.sorted(), order)
        assertEquals(order.size, order.toSet().size)
        inACard("No voices yet").assertExists()
        // the page's own title is "Voice" and is not a section: there is one "Voice" on the page
        rule.onAllNodesWithText("Voice", useUnmergedTree = true).assertCountEquals(1)
        rule.onAllNodesWithText("Talking").assertCountEquals(0)
    }

    @Test fun everyLicenceRowOpensItsOwnLicence() {
        val opened = mutableListOf<Licence>()
        rule.setContent { DemoTheme(ThemeMode.Light) { AboutContent("1.0", { opened += it }, onBack = {}) } }
        for (licence in Licence.entries) {
            rule
                .onNodeWithTag("licence_${licence.name}")
                .performScrollTo()
                .performClick()
        }
        assertEquals(Licence.entries.toList(), opened)
    }

    @Test fun aLicenceReadsWordForWord() {
        val resources = ApplicationProvider.getApplicationContext<Application>().resources

        fun String.words() = split(Regex("\\s+")).filter { it.isNotEmpty() }
        val says =
            mapOf(
                Licence.LlamaCpp to "The ggml authors",
                Licence.Figtree to "The Figtree Project Authors",
                Licence.SourceSerif to "Source",
                Licence.Jetpack to "Apache License",
            )
        for (licence in Licence.entries) {
            val file = resources.openRawResource(licence.text).bufferedReader().use { it.readText() }
            val shown = licenceText(resources, licence)
            assertEquals(licence.name, file.words(), shown.words())
            assertTrue(licence.name, says.getValue(licence) in shown)
        }
        // the app's copy is the licence of the llama.cpp it is built with
        val upstream = File("../../sdk/native/third_party/llama.cpp/LICENSE").readText()
        assertEquals(upstream.words(), licenceText(resources, Licence.LlamaCpp).words())
    }
}
