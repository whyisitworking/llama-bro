package com.suhel.llamabro.demo.runtime

import com.suhel.llamabro.Model
import com.suhel.llamabro.demo.data.settings.LoadConfig
import com.suhel.llamabro.hub.HfModel

/**
 * Tests' way to put [key] in memory: [ModelHost.hold]'s model alone, its lease released at once, so the next `hold` of
 * another key may close it. The app always holds a lease while it uses a model.
 */
suspend fun ModelHost.use(key: HfModel, config: LoadConfig, keepConfig: () -> Boolean = { false }): Model =
    hold(key, config, keepConfig).also { it.release() }.model
