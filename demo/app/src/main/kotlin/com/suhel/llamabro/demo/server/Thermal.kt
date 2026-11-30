package com.suhel.llamabro.demo.server

import android.os.PowerManager
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flow

/**
 * How hot the phone runs, as Android says (docs/design/server.md §3: shown, not acted on): [status] is
 * `PowerManager.currentThermalStatus` (`THERMAL_STATUS_NONE` 0 to `THERMAL_STATUS_SHUTDOWN` 6).
 */
data class Thermal(val status: Int)

/** The phone's [Thermal] now and every [periodMillis] after, while collected. */
fun thermalReadings(power: PowerManager, periodMillis: Long = PERIOD_MILLIS): Flow<Thermal> =
    flow {
        while (true) {
            emit(Thermal(power.currentThermalStatus))
            delay(periodMillis)
        }
    }.distinctUntilChanged()

private const val PERIOD_MILLIS = 10_000L
