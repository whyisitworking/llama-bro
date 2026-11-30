package com.suhel.llamabro.demo.server

import com.suhel.llamabro.server.ServerEvent
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import java.util.concurrent.ConcurrentHashMap

/**
 * One request in server mode's log: [time] is when it arrived (epoch millis); a request turned away before it reached
 * the model has no [method], [millis] or token counts.
 */
data class LogLine(
    val time: Long,
    val client: String,
    val method: String?,
    val path: String,
    val status: Int,
    val millis: Long?,
    val promptTokens: Int?,
    val predictedTokens: Int?,
) {
    /**
     * The tokens written a second, over the request's whole time, the prompt's reading included, as the person on the
     * other end saw it. Null for one that wrote nothing.
     */
    val tokensPerSecond: Double?
        get() {
            val tokens = predictedTokens ?: 0
            val time = millis ?: 0L
            return if (tokens > 0 && time > 0) tokens * MILLIS_PER_SECOND / time else null
        }

    private companion object {
        const val MILLIS_PER_SECOND = 1_000.0
    }
}

/**
 * The requests so far: the newest [lines], and what those can't say. [asked] is whether any request has come, which is
 * true before the first has ended and has its line. [tokensPerSecond] is the last one's that wrote anything, whose line
 * may be gone by now.
 */
data class RequestLog(
    val lines: List<LogLine> = emptyList(),
    val asked: Boolean = false,
    val tokensPerSecond: Double? = null,
)

/**
 * The server's events as a [log], its lines newest first, at most [MAX_LINES]: a request is one line once it ends (its
 * start and end joined by id), a refusal one line at once. An end whose start the server's events dropped is no line.
 * It is the app's: serving again goes on with it.
 */
class ServerLog(private val clock: () -> Long) {
    private val started = ConcurrentHashMap<Long, Pair<Long, ServerEvent.RequestStarted>>()
    private val _log = MutableStateFlow(RequestLog())
    val log: StateFlow<RequestLog> = _log.asStateFlow()

    private val _busy = MutableStateFlow(0)

    /** The requests under way now: started and not yet ended. A refusal never reached the model, so it is none. */
    val busy: StateFlow<Int> = _busy.asStateFlow()

    fun record(event: ServerEvent) {
        when (event) {
            is ServerEvent.RequestStarted -> {
                started[event.id] = clock() to event
                // before the count rises: a request under way has always been asked
                _log.update { it.copy(asked = true) }
                _busy.value = started.size
            }

            is ServerEvent.RequestEnded -> {
                val (time, start) = started.remove(event.id) ?: return
                _busy.value = started.size
                add(
                    LogLine(
                        time,
                        start.client,
                        start.method,
                        start.path,
                        event.status,
                        event.millis,
                        event.promptTokens,
                        event.predictedTokens,
                    ),
                )
            }

            is ServerEvent.Rejected -> {
                add(LogLine(clock(), event.client, null, event.path, event.status, null, null, null))
            }
        }
    }

    /** Forgets the requests still open: a stopped server ends none of them in its events. */
    fun forgetOpen() {
        started.clear()
        _busy.value = 0
    }

    private fun add(line: LogLine) =
        _log.update { log ->
            RequestLog(
                lines = (listOf(line) + log.lines).take(MAX_LINES),
                asked = true,
                tokensPerSecond = line.tokensPerSecond ?: log.tokensPerSecond,
            )
        }

    private companion object {
        const val MAX_LINES = 200
    }
}
