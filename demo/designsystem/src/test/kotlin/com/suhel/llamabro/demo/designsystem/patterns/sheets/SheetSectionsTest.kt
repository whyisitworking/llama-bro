package com.suhel.llamabro.demo.designsystem.patterns.sheets

import androidx.compose.foundation.layout.Column
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.suhel.llamabro.demo.designsystem.foundation.DemoTheme
import com.suhel.llamabro.demo.designsystem.foundation.ThemeMode
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** A sheet's sections come and go (the chat's model sheet's "Use for new chats") without redrawing the others. */
@RunWith(AndroidJUnit4::class)
class SheetSectionsTest {
    @get:Rule
    val rule = createComposeRule()

    @Test
    fun aSectionThatComesAndGoesLeavesTheOthersAsTheyWere() {
        var offered by mutableStateOf(false)
        var made = 0
        rule.setContent {
            DemoTheme(ThemeMode.Light) {
                Column {
                    ChoiceBody("Models") {
                        if (offered) list(key = "offer") { row { Text("Use for new chats") } }
                        for (name in listOf("labelled" to "On this phone", "unlabelled" to null)) {
                            list(name.second, key = name.first) {
                                row {
                                    remember { made++ }
                                    Text(name.first)
                                }
                            }
                        }
                    }
                }
            }
        }
        rule.waitForIdle()
        assertEquals(2, made)
        offered = true
        rule.waitForIdle()
        rule.onNodeWithText("Use for new chats").assertExists()
        offered = false
        rule.waitForIdle()
        assertEquals("the rows were kept", 2, made)
    }
}
