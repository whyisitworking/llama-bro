package com.suhel.llamabro.spi

import android.net.TrafficStats
import com.suhel.llamabro.InternalLlamaBroApi
import kotlinx.coroutines.ThreadContextElement
import kotlin.coroutines.AbstractCoroutineContextElement
import kotlin.coroutines.CoroutineContext
import kotlin.coroutines.EmptyCoroutineContext

/**
 * A coroutine context that tags every socket opened under it with [tag] for Android's per-app network accounting
 * (`TrafficStats`), on whichever thread the coroutine runs, and puts the thread's own tag back when it leaves.
 * StrictMode's untagged-socket guard wants every socket tagged
 * ([D240](https://github.com/whyisitworking/llama-bro/blob/main/docs/decisions.md#d240)).
 * Empty off Android (the host tests' JVM), where there is no accounting. Public under the opt-in marker so that the
 * hub and the server can tag theirs.
 */
@InternalLlamaBroApi
public fun socketTag(tag: Int): CoroutineContext = if (ON_ANDROID) SocketTag(tag) else EmptyCoroutineContext

/** The hub's downloads and lookups. */
@InternalLlamaBroApi
public const val HUB_SOCKETS: Int = 0x4C42_0001

/** `llamabro-server`'s listening socket and its connections. */
@InternalLlamaBroApi
public const val SERVER_SOCKETS: Int = 0x4C42_0002

// Android's runtime, ART, still names itself Dalvik; a desktop JVM never does
private val ON_ANDROID = System.getProperty("java.vm.name") == "Dalvik"

private class SocketTag(private val tag: Int) :
    AbstractCoroutineContextElement(SocketTag),
    ThreadContextElement<Int> {
    companion object Key : CoroutineContext.Key<SocketTag>

    override fun updateThreadContext(context: CoroutineContext): Int {
        val before = TrafficStats.getThreadStatsTag()
        TrafficStats.setThreadStatsTag(tag)
        return before
    }

    override fun restoreThreadContext(context: CoroutineContext, oldState: Int) {
        TrafficStats.setThreadStatsTag(oldState)
    }
}
