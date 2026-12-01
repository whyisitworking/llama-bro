package com.suhel.llamabro.demo.designsystem.layout

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import com.suhel.llamabro.demo.designsystem.foundation.LocalDemoColors

/** The ground under every screen, at the app's root: the canvas colour across the whole window. */
@Composable
fun AppCanvas(modifier: Modifier = Modifier, content: @Composable BoxScope.() -> Unit) {
    Box(Modifier.fillMaxSize().background(LocalDemoColors.current.canvas).then(modifier), content = content)
}
