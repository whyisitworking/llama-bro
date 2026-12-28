package com.suhel.llamabro.internal

import com.suhel.llamabro.DeviceKind

/**
 * Why speculative decoding isn't on by default ([com.suhel.llamabro.Speculative.Off]) for a chip; an app's own choice
 * runs on every chip (D299). A chip gets MTP by default only if it is measured faster on both prefill and decode for a
 * 2K prompt with a 256-token reply; plain decoding (upstream's default) wins ties (F67). That is no chip today, so the
 * default sends no speculative setting at all. The reasons reach apps through `LoadReport`, so they cite no finding
 * (F67, F68, F221, F253 are the measurements).
 */
internal object MtpPolicy {
    fun reason(kind: DeviceKind): String =
        when (kind) {
            DeviceKind.Npu -> {
                // at b12979 MTP decodes about 10% faster but prefills about 14% slower: F67's rule keeps it off (F221)
                "MTP measured slower to prefill on the NPU, though about 10% faster to decode; for JSON or tool " +
                    "calls set Speculative.Mtp(4), about 1.5x decode"
            }

            DeviceKind.Gpu -> {
                // one run each at b13729: MTP slower for prose and JSON, DFlash about 1.2x plain for JSON (F253)
                "MTP measured slower on the GPU, for prose and for JSON"
            }

            DeviceKind.Cpu -> "MTP measured slower or no faster on the CPU"
        }
}
