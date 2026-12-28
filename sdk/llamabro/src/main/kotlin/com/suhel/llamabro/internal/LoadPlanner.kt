package com.suhel.llamabro.internal

import com.suhel.llamabro.Backend
import com.suhel.llamabro.DevicePolicy
import com.suhel.llamabro.FileSource
import com.suhel.llamabro.LlamaBroException
import com.suhel.llamabro.LoadReport
import com.suhel.llamabro.ModelConfig
import com.suhel.llamabro.ModelSource

/**
 * Decides which devices a model may be tried on, once, for both [DeviceFallback] (the load) and [FitEstimator] (the
 * estimate), so that the two cannot disagree: the policy's candidates in order, and the reason a device it ruled out is
 * reported with. It runs nothing and reads no model.
 */
internal object LoadPlanner {
    /**
     * [skipped] are devices the policy ruled out before any candidate (a backend that failed to load, say); [candidates]
     * are the devices to try, in order. [encoderPolicy] is the image encoder's, only when the source has an `mmproj`.
     */
    class Plan(
        val encoderPolicy: DevicePolicy?,
        val skipped: List<LoadReport.Attempt>,
        val candidates: List<DeviceResolver.Candidate>,
    )

    /** Throws [LlamaBroException.DeviceUnavailable] when `encoderDevice = Only(kind)` has no device (D53). */
    fun plan(source: ModelSource, config: ModelConfig, backends: List<Backend>): Plan {
        val encoderPolicy = config.encoderDevice.takeIf { (source as? FileSource)?.mmproj != null }
        requireEncoderDevice(encoderPolicy, backends)
        val devices = DeviceResolver.plan(config.devicePolicy, backends)
        return Plan(encoderPolicy, devices.skipped, devices.candidates)
    }

    private fun requireEncoderDevice(policy: DevicePolicy?, backends: List<Backend>) {
        if (policy !is DevicePolicy.Only) return
        val plan = DeviceResolver.plan(policy, backends)
        if (plan.candidates.isEmpty()) {
            throw LlamaBroException.DeviceUnavailable(
                policy.kind,
                "no ${policy.kind.name} device for the image encoder: " + plan.skipped.joinToString("; ") { it.reason },
                null,
            )
        }
    }
}
