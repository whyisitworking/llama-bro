package com.suhel.llamabro.demo.runtime

import com.suhel.llamabro.DeviceKind
import com.suhel.llamabro.DevicePolicy
import com.suhel.llamabro.LoadReport
import com.suhel.llamabro.demo.R
import com.suhel.llamabro.demo.data.ChipChoice
import com.suhel.llamabro.demo.data.ContextChoice
import com.suhel.llamabro.demo.text.UiText
import com.suhel.llamabro.demo.text.Untranslated
import com.suhel.llamabro.demo.text.uiText

/**
 * A model that runs on another chip than the one chosen in Settings › Processor (D72): where it runs ([runsOn]), the
 * chip chosen ([wanted]) and [why], in plain words ("the GPU couldn't load it").
 */
data class ChipFallback(val runsOn: DeviceKind, val wanted: DeviceKind, val why: UiText) {
    /** The line under the choice in Settings › Processor. */
    val line: UiText get() = uiText(R.string.runs_on_fallback, runsOn.label, why)
}

/** A chip as the person reads it: "NPU", "GPU", "CPU". */
val DeviceKind.label: String get() = name.uppercase()

/**
 * Where this load landed against [policy], or null when it is on the chip asked for. `Auto` asks for no chip in
 * particular, so it never falls back: it is the fastest chip that loaded. The SDK's reasons are written for developers
 * (a backend's error, a native message), so only their gist is said.
 */
fun LoadReport.fallbackFrom(policy: DevicePolicy): ChipFallback? {
    val wanted = (policy as? DevicePolicy.Prefer)?.kind ?: return null
    if (device == wanted) return null
    // the model's own attempt on that chip; a line about the image encoder moving is a detail of it, said only when
    // there is no other
    val ofWanted = attempts.filter { it.kind == wanted }
    val attempt = ofWanted.lastOrNull { !it.reason.startsWith(ENCODER_LINE) } ?: ofWanted.lastOrNull()
    return ChipFallback(device, wanted, fallbackWhy(wanted, attempt != null, attempt?.deviceName))
}

/**
 * Why [wanted] wasn't used: it wasn't [tried] at all (no backend for it in the app), its backend had no device here
 * ([deviceName] null), or a load on it failed. A load that fails for memory doesn't fall back (the SDK stops
 * there), so a failed load is said plainly.
 */
internal fun fallbackWhy(wanted: DeviceKind, tried: Boolean, deviceName: String?): UiText =
    when {
        !tried -> uiText(R.string.runs_on_why_none, wanted.label)
        deviceName == null -> uiText(R.string.runs_on_why_unavailable, wanted.label)
        else -> uiText(R.string.runs_on_why_failed, wanted.label)
    }

/** How the SDK starts the line for an image encoder that moved to follow the model (`LlamaBroRuntime`). */
@Untranslated("matched against the SDK's own line, which is English")
private const val ENCODER_LINE = "image encoder"

/**
 * The line under Settings › Processor's choice (D72) for the model in memory ([ready], null when none): where it runs
 * and why when it was loaded for the chip [chosen] and landed elsewhere, or, while it is still the one loaded for an
 * earlier choice, when it moves; null when there is nothing to say.
 */
fun runsOnLine(ready: HostState.Ready?, chosen: ChipChoice, replying: Boolean): UiText? {
    ready ?: return null
    val report = ready.model.loadReport
    val policy = ready.config.policy
    if (policy == chosen.policy) return report.fallbackFrom(policy)?.line
    // already on the chip chosen (Auto landed there): nothing moves for the person, though the model still reloads
    // under the new choice, since Prefer and Auto fall back in different orders
    if (chosen.kind == report.device) return null
    val chip = chosen.kind?.label
    return when {
        chip == null && replying -> uiText(R.string.runs_on_moves_fastest_after_reply)
        chip == null -> uiText(R.string.runs_on_moves_fastest_next_message)
        replying -> uiText(R.string.runs_on_moves_after_reply, chip)
        else -> uiText(R.string.runs_on_moves_next_message, chip)
    }
}

/**
 * The line under Settings › Inference's context length for the model in memory ([ready], null when none): while it is
 * still the one loaded for another length than the one [chosen], when it reloads at the new one, as [runsOnLine] says
 * when a chip change moves it; null when there is nothing to say.
 */
fun contextLine(ready: HostState.Ready?, chosen: ContextChoice, replying: Boolean): UiText? {
    if (ready == null || ready.config.context == chosen.size) return null
    val size = chosen.tokens?.let(::kTokens)
    return when {
        size == null && replying -> uiText(R.string.context_reloads_most_after_reply)
        size == null -> uiText(R.string.context_reloads_most_next_message)
        replying -> uiText(R.string.context_reloads_after_reply, size)
        else -> uiText(R.string.context_reloads_next_message, size)
    }
}

/**
 * A token count in whole thousands of 1,024, rounded down so it never claims more than there is: "15k" for 15 872.
 * Settings › Memory's sizes and lines read it.
 */
internal fun kTokens(tokens: Int): String = "${tokens / TOKENS_PER_K}k"

private const val TOKENS_PER_K = 1_024
