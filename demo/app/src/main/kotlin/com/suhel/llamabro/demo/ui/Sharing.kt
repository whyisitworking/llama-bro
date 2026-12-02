package com.suhel.llamabro.demo.ui

import kotlinx.coroutines.flow.SharingStarted

/**
 * How a screen's view model shares its flows: while the screen collects them, and five seconds past, so a rotation or
 * a quick trip away doesn't restart their work.
 */
internal val WhileOnScreen: SharingStarted = SharingStarted.WhileSubscribed(5_000)
