package com.suhel.llamabro.demo.designsystem.components

import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.suhel.llamabro.demo.designsystem.foundation.DemoTheme
import com.suhel.llamabro.demo.designsystem.foundation.ThemeMode
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** D185: a secret is masked to a screen reader and has no clear shortcut that would offer it back. */
@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "w411dp-h891dp")
class SecretFieldTest {
    @get:Rule
    val rule = createComposeRule()

    @Test
    fun theFieldIsAPasswordAndHasNoClearAction() {
        rule.setContent { DemoTheme(ThemeMode.Light) { SecretField("hf_abc123", {}, "Paste your token") } }
        rule.onNode(SemanticsMatcher.keyIsDefined(SemanticsProperties.Password)).assertExists()
        rule.onAllNodesWithContentDescription("Clear").assertCountEquals(0)
    }

    @Test
    fun aSearchFieldWithTextStillOffersClear() {
        rule.setContent { DemoTheme(ThemeMode.Light) { SearchField("qwen", {}, "Search") } }
        rule.onAllNodesWithContentDescription("Clear").assertCountEquals(1)
    }
}
