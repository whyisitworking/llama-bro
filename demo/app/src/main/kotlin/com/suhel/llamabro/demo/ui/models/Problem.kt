package com.suhel.llamabro.demo.ui.models

import androidx.compose.runtime.Immutable
import com.suhel.llamabro.demo.text.UiText

/**
 * A change that didn't happen, as a line under the Models page's field or a model's card: [lead] says what was lost in
 * one complete sentence ("Couldn't remove Qwen3.5 4B.", drawn in the danger ink) and [text] what to do about it.
 */
@Immutable
data class Problem(val lead: UiText, val text: UiText)
