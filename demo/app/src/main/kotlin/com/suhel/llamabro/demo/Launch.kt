package com.suhel.llamabro.demo

import android.util.Log
import com.suhel.llamabro.LlamaBro
import com.suhel.llamabro.demo.data.ChatRepository
import com.suhel.llamabro.demo.data.SettingsRepository
import com.suhel.llamabro.demo.models.DeviceFacts
import com.suhel.llamabro.demo.text.Untranslated
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/**
 * What a dead process left, cleared once per process before the engine's first turn: a reply left `Streaming` becomes
 * `Stopped`, then the files no row names are swept. Run any later and it would mark a reply this process has just
 * started as stopped. A step that fails is logged by its type and leaves the next to run.
 */
@Untranslated("the steps' names go to the log")
internal class LaunchRecovery(private val chats: ChatRepository, scope: CoroutineScope) {
    private val work =
        scope.async(start = CoroutineStart.LAZY) {
            step("recover interrupted replies") { chats.recoverInterrupted() }
            step("sweep orphan files") { chats.sweepOrphans() }
        }

    /** Starts it at launch. */
    fun start() {
        work.start()
    }

    /** Waits for it, starting it if launch didn't. */
    suspend fun await() = work.await()

    private suspend fun step(what: String, block: suspend () -> Unit) {
        try {
            block()
        } catch (e: CancellationException) {
            throw e
        } catch (
            @Suppress("TooGenericExceptionCaught") e: Exception,
        ) {
            // each recovery step is best effort: one that fails mustn't stop the launch
            Log.w("LaunchRecovery", "could not $what: ${e.javaClass.simpleName}")
        }
    }
}

/**
 * The phone's memory budget (half its RAM, D101) and chips, read from the SDK once, by the first to ask (two first
 * asks share the one read, ~800 ms on the phone); the chip fits use is the one chosen in Settings › Processor when this
 * phone has it (D72).
 */
internal class PhoneDevices(
    private val llamaBro: LlamaBro,
    private val settings: SettingsRepository,
    private val scope: CoroutineScope,
) {
    private val read = scope.async(Dispatchers.Default, start = CoroutineStart.LAZY) { DeviceFacts.read(llamaBro) }

    suspend fun facts(): DeviceFacts =
        read.await().preferring(
            settings.settings
                .first()
                .chip.kind,
        )

    /**
     * Reads them in the background as the app starts: they are local, but the first read asks the SDK for its devices,
     * and the Models page and a model's card wait for them to draw their fit.
     */
    fun readEarly() {
        scope.launch(Dispatchers.Default) { facts() }
    }
}
