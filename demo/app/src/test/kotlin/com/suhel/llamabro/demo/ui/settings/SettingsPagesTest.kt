package com.suhel.llamabro.demo.ui.settings

import android.app.Application
import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.assertIsSelected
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
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.suhel.llamabro.demo.data.AppLayout
import com.suhel.llamabro.demo.data.ContextChoice
import com.suhel.llamabro.demo.data.ReplyLength
import com.suhel.llamabro.demo.designsystem.foundation.DemoTheme
import com.suhel.llamabro.demo.designsystem.foundation.ThemeMode
import org.commonmark.parser.Parser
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
        rule.onNodeWithText("Chats open from the side").assertExists()
        rule.onNodeWithText("A chats page, with tabs").assertExists()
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
            DemoTheme(ThemeMode.Light) {
                DefaultModelContent(DefaultModelState(null, DefaultModelPreviewModels), {}, {})
            }
        }
        val labels = listOf("Automatic", "On this phone").map { rule.onNodeWithText(it).fetchSemanticsNode() }
        assertTrue(labels[0].boundsInRoot.top < inACard("Last used").fetchSemanticsNode().boundsInRoot.top)
        assertTrue(labels[0].boundsInRoot.top < labels[1].boundsInRoot.top)
        // under a gigabyte, a size is in megabytes
        rule.onNodeWithText("739\u00A0MB", useUnmergedTree = true).assertExists()
    }

    @Test fun aDefaultModelThatIsGoneIsTheChosenRowAndOffAndAnotherCanBePicked() {
        val picked = mutableListOf<String?>()
        rule.setContent {
            DemoTheme(ThemeMode.Light) {
                DefaultModelContent(
                    DefaultModelState("unsloth/Qwen3.5-4B-GGUF:Q4_K_M", DefaultModelPreviewModels),
                    { picked += it },
                    {},
                )
            }
        }
        rule
            .onNodeWithText("Qwen3.5 4B")
            .assertIsSelected()
            .assertIsNotEnabled()
            .assert(hasText("Not on this phone"))
        rule.onNodeWithText("Last used").assertIsNotSelected()
        rule.onNodeWithText("Qwen3.5 0.8B").assertIsNotSelected().performClick()
        assertEquals(listOf<String?>(DefaultModelPreviewModels[0].key.toString()), picked)
    }

    @Test fun noModelsIsOneGreyLineWhoseLinkOpensModels() {
        var opened = 0
        rule.setContent {
            DemoTheme(ThemeMode.Light) {
                InferenceContent(
                    InferenceState(ContextChoice.Automatic, null, ReplyLength.Automatic, emptyList()),
                    onContext = {},
                    onLength = {},
                    onOpen = {},
                    onBack = {},
                    onGetModels = { opened++ },
                )
            }
        }
        rule.onNodeWithTag("inference_no_models").performScrollTo()
        inACard("No chat models on this phone yet.").assertDoesNotExist()
        rule.onNodeWithText("Get a model").performClick()
        assertEquals(1, opened)
    }

    @Test fun aTokenThatCouldntBeSavedSaysSoUnderTheFieldAndCloses() {
        var closed = 0
        rule.setContent {
            DemoTheme(ThemeMode.Light) {
                TokenContent(
                    hasToken = false,
                    text = "hf_abc",
                    onText = {},
                    onSave = {},
                    removing = false,
                    onAskRemove = {},
                    onRemove = {},
                    onGetToken = {},
                    onBack = {},
                    failure = TokenFailure.Save,
                    onDismissFailure = { closed++ },
                )
            }
        }
        rule.onNodeWithText("Couldn't save the token. Try again.", substring = true).assertExists()
        val field = rule.onNodeWithTag("token_field").fetchSemanticsNode().boundsInRoot
        val line = rule.onNodeWithTag("token_failure").fetchSemanticsNode().boundsInRoot
        assertTrue("under the field", line.top >= field.bottom)
        rule.onNodeWithContentDescription("Dismiss").performClick()
        assertEquals(1, closed)
    }

    @Test fun aTokenCanBeFetchedOnlyByATapAndRemovedOnlyByItsQuestionsAnswer() {
        val did = mutableListOf<String>()
        var removing by mutableStateOf(false)
        rule.setContent {
            DemoTheme(ThemeMode.Light) {
                TokenContent(
                    hasToken = true,
                    text = "",
                    onText = {},
                    onSave = {},
                    removing = removing,
                    onAskRemove = { removing = it },
                    onRemove = { did += "remove" },
                    onGetToken = { did += "get" },
                    onBack = {},
                )
            }
        }
        rule.waitForIdle()
        assertEquals(emptyList<String>(), did)
        rule.onNodeWithText("Get a token on Hugging Face").performClick()
        rule.onNodeWithTag("token_remove").performScrollTo().performClick()
        rule.onNodeWithText("Remove your Hugging Face token?").assertExists()
        rule
            .onNodeWithText("You'll need to add one again to download models that need you to sign in.")
            .assertExists()
        rule.onNodeWithText("Cancel").performScrollTo().performClick()
        assertEquals("asking and cancelling remove nothing", listOf("get"), did)
        rule.onNodeWithTag("token_remove").performScrollTo().performClick()
        rule.onNodeWithText("Remove").performScrollTo().performClick()
        assertEquals("a double tap's second tap removes nothing", listOf("get"), did)
        rule.mainClock.advanceTimeBy(PAST_A_DOUBLE_TAP)
        rule.onNodeWithText("Remove").performClick()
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

    @Test fun everyVoiceSectionIsALabelOverACardOrTheLineThatSaysItIsEmpty() {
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
                "Reply voice",
                "No voices yet. Talk with a model that speaks once, and its voices show here.",
                "Captions",
                "Caption what you say",
                "Dictation",
            ).map(::top)
        assertEquals(order.sorted(), order)
        assertEquals(order.size, order.toSet().size)
        inACard("No voices yet. Talk with a model that speaks once, and its voices show here.").assertDoesNotExist()
        inACard("Caption what you say").assertExists()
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

    @Test fun theLicencesNameIsTheSheetsHeading() {
        rule.setContent {
            DemoTheme(ThemeMode.Light) { Column { LicenceContent(Licence.CommonMark, "Its text.") } }
        }
        rule
            .onNodeWithText("commonmark-java")
            .assert(SemanticsMatcher.keyIsDefined(SemanticsProperties.Heading))
        rule.onNodeWithText("BSD 2-Clause licence").assertExists()
    }

    @Test fun aLicenceReadsWordForWord() {
        val resources = ApplicationProvider.getApplicationContext<Application>().resources

        fun String.words() = split(Regex("\\s+")).filter { it.isNotEmpty() }
        val says =
            mapOf(
                Licence.LlamaCpp to "The ggml authors",
                Licence.CppHttplib to "yhirose",
                Licence.NlohmannJson to "Niels Lohmann",
                Licence.RotateBits to "William Casarin",
                Licence.PublicDomain to "subprocess.h",
                Licence.LibCxx to "LLVM Exceptions",
                Licence.Libraries to "How to apply the Apache License to your work",
                Licence.CommonMark to "Atlassian Pty Ltd",
                Licence.Autolink to "Robin Stocker",
                Licence.Slf4j to "QOS.ch",
                Licence.Figtree to "The Figtree Project Authors",
                Licence.SourceSerif to "Source",
            )

        fun textOf(licence: Licence) = resources.openRawResource(licence.text).bufferedReader().use { it.readText() }
        for (licence in Licence.entries) {
            val shown = licenceText(resources, licence)
            assertEquals(licence.name, textOf(licence).words(), shown.words())
            assertTrue(licence.name, says.getValue(licence) in shown)
        }
        // the app's copy is the licence of the llama.cpp it is built with
        val upstream = File("../../sdk/native/third_party/llama.cpp/LICENSE").readText()
        assertEquals(upstream.words(), licenceText(resources, Licence.LlamaCpp).words())
        // the Apache licence is whole, as in the repository
        assertEquals(File("../../LICENSE").readText(), textOf(Licence.Libraries))
        // the native libraries' notices are those llama.cpp vendors
        val vendor = "../../sdk/native/third_party/llama.cpp/vendor"
        assertEquals(File("$vendor/cpp-httplib/LICENSE").readText(), textOf(Licence.CppHttplib))
        assertEquals(File("$vendor/hash/rotate-bits/LICENSE.md").readText(), textOf(Licence.RotateBits))
        // the public-domain parts each say so in their own words, as their sources do
        val publicDomain = licenceText(resources, Licence.PublicDomain)
        for (part in listOf("stb_image", "miniaudio", "SHA-256", "subprocess.h")) assertTrue(part, part in publicDomain)
        assertTrue(File("$vendor/hash/sha256/LICENSE").readText().trim() in textOf(Licence.PublicDomain))
        // commonmark-java's is the one in its own jar
        val jars =
            Parser::class.java.classLoader!!
                .getResources("META-INF/LICENSE.txt")
                .toList()
        assertTrue(jars.any { it.readText() == textOf(Licence.CommonMark) })
        // SLF4J's is the one in its own jar, whose lines end in CRLF
        assertTrue(jars.any { it.readText().words() == textOf(Licence.Slf4j).words() })
    }

    private companion object {
        /** Longer than a double tap: the question's answer takes touch again. */
        const val PAST_A_DOUBLE_TAP = 500L
    }
}
