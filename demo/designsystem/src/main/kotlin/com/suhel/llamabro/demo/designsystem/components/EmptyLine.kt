package com.suhel.llamabro.demo.designsystem.components

import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import com.suhel.llamabro.demo.designsystem.foundation.DemoType
import com.suhel.llamabro.demo.designsystem.foundation.LocalDemoColors

/**
 * The serif greeting of an empty chat ("What's on your mind?"), and nothing else: an error, an empty list or a search
 * with no results is a [Notice], one plain line where the content would be.
 */
@Composable
fun EmptyLine(text: String, modifier: Modifier = Modifier) {
    Text(
        text,
        modifier,
        color = LocalDemoColors.current.ink,
        style = DemoType.displayHero,
        textAlign = TextAlign.Center,
    )
}
