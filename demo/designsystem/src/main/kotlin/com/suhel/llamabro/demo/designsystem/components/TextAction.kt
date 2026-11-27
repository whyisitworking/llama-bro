package com.suhel.llamabro.demo.designsystem.components

import androidx.compose.runtime.Immutable

/** A labelled action: the words a button says and what it does (D184). */
@Immutable
data class TextAction(val label: String, val onClick: () -> Unit)
