package com.suhel.llamabro.demo.ui.chat

import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import com.suhel.llamabro.demo.R
import com.suhel.llamabro.demo.designsystem.components.EmptyLine
import com.suhel.llamabro.demo.designsystem.components.Logo
import com.suhel.llamabro.demo.designsystem.components.LogoSize
import com.suhel.llamabro.demo.designsystem.foundation.DemoSpacing
import com.suhel.llamabro.demo.designsystem.layout.Centered
import com.suhel.llamabro.demo.designsystem.layout.Stack
import com.suhel.llamabro.demo.designsystem.patterns.chat.StarterChips

/** The starter prompts of an empty chat (plain, everyday wording). */
val StarterPrompts =
    listOf(R.string.chat_starter_plan_week, R.string.chat_starter_explain, R.string.chat_starter_write_message)

/** A chat with no messages: the 72 dp logo (D161), the serif line and three starter chips. */
@Composable
fun EmptyChat(onStarter: (String) -> Unit, modifier: Modifier = Modifier) {
    Centered(modifier) {
        Stack(DemoSpacing.item, horizontalAlignment = Alignment.CenterHorizontally) {
            Logo(LogoSize.Empty)
            EmptyLine(stringResource(R.string.common_whats_on_your_mind))
        }
        StarterChips(StarterPrompts.map { stringResource(it) }, onStarter)
    }
}
