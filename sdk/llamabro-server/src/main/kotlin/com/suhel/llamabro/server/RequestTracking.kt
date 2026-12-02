package com.suhel.llamabro.server

import io.ktor.http.HttpStatusCode
import io.ktor.server.application.ApplicationCall
import io.ktor.server.request.httpMethod
import io.ktor.server.request.path
import io.ktor.server.request.userAgent
import kotlin.time.TimeSource

/** What a request ended with, for [ServerEvent.RequestEnded]: a 500 until something answers. */
internal class Outcome {
    var status: Int = HttpStatusCode.InternalServerError.value

    /** The tokens a forwarded reply counted, when it was one. */
    var tokens: TokenCounts? = null
}

/** Reports [call]'s start and end as request [id] around [block], whose [Outcome] says what was answered. */
internal suspend fun tracked(
    call: ApplicationCall,
    id: Long,
    emit: (ServerEvent) -> Unit,
    block: suspend (Outcome) -> Unit,
) {
    val request = call.request
    emit(
        ServerEvent.RequestStarted(
            id,
            request.local.remoteAddress,
            request.httpMethod.value,
            request.path(),
            request.userAgent(),
        ),
    )
    val began = TimeSource.Monotonic.markNow()
    val outcome = Outcome()
    try {
        block(outcome)
    } finally {
        val counts = outcome.tokens?.counts()
        emit(
            ServerEvent.RequestEnded(
                id,
                outcome.status,
                began.elapsedNow().inWholeMilliseconds,
                counts?.prompt,
                counts?.predicted,
            ),
        )
    }
}
