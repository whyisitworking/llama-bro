package com.suhel.llamabro.server

import com.suhel.llamabro.Endpoint
import org.junit.Assert.assertEquals
import org.junit.Test

/** The route table is the design's (docs/design/server.md, §2 Routes), one row per `Endpoint` it serves. */
class RouteTableTest {
    // audio comes with its own routes, the realtime socket isn't in v1, and System One isn't a llama-server route
    private val notForwarded = setOf(Endpoint.Transcriptions, Endpoint.SystemOne)

    // they change or save the shared model, as upstream gates them behind --props and --slot-save-path
    private val offByDefault = setOf(Endpoint.PropsSet, Endpoint.LoraAdaptersSet, Endpoint.SlotsAction)

    /** Every public constant of [Endpoint]; internal ones have mangled getters, which the `$` leaves out. */
    private val publicEndpoints: List<Endpoint> =
        Endpoint.Companion::class.java.methods
            .filter { it.returnType == Endpoint::class.java && it.parameterCount == 0 && '$' !in it.name }
            .map { it.invoke(Endpoint.Companion) as Endpoint }

    @Test
    fun everyEndpointHasItsDesignDefault() {
        val expected = (publicEndpoints - notForwarded).associateWith { it !in offByDefault }
        assertEquals(expected, routeTable.associate { it.endpoint to it.onByDefault })
    }

    // server.cpp's server_register_routes: each unprefixed path (and /v1/reranking) with the path we serve for its handler
    private val upstreamAliases =
        mapOf(
            "POST /chat/completions" to "/v1/chat/completions",
            "POST /chat/completions/input_tokens" to "/v1/chat/completions/input_tokens",
            "POST /completions" to "/completion",
            "POST /responses" to "/v1/responses",
            "POST /responses/input_tokens" to "/v1/responses/input_tokens",
            "POST /embedding" to "/embeddings",
            "POST /rerank" to "/v1/rerank",
            "POST /reranking" to "/v1/rerank",
            "POST /v1/reranking" to "/v1/rerank",
            "GET /models" to "/v1/models",
        )

    @Test
    fun eachCanonicalRouteIsItsEndpointsMethodAndPath() =
        routeTable.filter { it.aliasOf == null }.forEach { route ->
            // Ktor writes a path parameter {id_slot}, llamabro.h :id_slot
            val path = route.path.replace(Regex("\\{(\\w+)}"), ":$1")
            assertEquals(route.endpoint.toString(), "${route.method.value} $path")
        }

    @Test
    fun eachAliasIsUpstreamsAndSharesItsTargetsEndpointAndGate() {
        val aliases = routeTable.filter { it.aliasOf != null }
        assertEquals(upstreamAliases, aliases.associate { "${it.method.value} ${it.path}" to it.aliasOf })
        aliases.forEach { alias ->
            val target =
                routeTable.single {
                    it.aliasOf == null && it.method == alias.method && it.path == alias.aliasOf
                }
            assertEquals(target.endpoint, alias.endpoint)
            assertEquals(target.onByDefault, alias.onByDefault)
            assertEquals(target.answeredHere, alias.answeredHere)
        }
    }

    @Test
    fun noRouteTwice() = assertEquals(routeTable.size, routeTable.map { it.method to it.path }.toSet().size)
}
