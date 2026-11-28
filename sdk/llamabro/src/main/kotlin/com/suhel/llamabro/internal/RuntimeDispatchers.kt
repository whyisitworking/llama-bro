package com.suhel.llamabro.internal

import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers

/**
 * The two dispatchers the runtime decides, so a test can replace both: [io] for what blocks (native init and loads,
 * file and descriptor reads), [background] for the SDK's own long-lived coroutines (a conversation's pre-encode, a
 * realtime session's event loop).
 */
internal class RuntimeDispatchers(
    val io: CoroutineDispatcher = Dispatchers.IO,
    val background: CoroutineDispatcher = Dispatchers.Default,
)
