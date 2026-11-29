package com.suhel.llamabro.server

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * The Cors.None decision as upstream's `request_origin_is_allowed` and `request_host_is_allowed` make it
 * (server-http.cpp:79-167); each expected value is read off that code.
 */
class CrossOriginTest {
    private fun allowed(
        local: String = "127.0.0.1",
        host: String? = "localhost:80",
        origin: String? = null,
        site: String? = null,
        mode: String? = null,
        method: String = "GET",
        frontend: Boolean = false,
    ) = originAllowed(local, host, origin, site, mode, method, frontend)

    @Test
    fun aRebindingHostOnLoopbackIsRefused() {
        assertEquals(false, allowed(local = "127.0.0.1", host = "evil.example:80"))
        assertEquals(false, allowed(local = "0:0:0:0:0:0:0:1", host = "evil.example:80"))
        assertEquals(false, allowed(local = "::1", host = "evil.example:80"))
        assertEquals(false, allowed(local = "127.0.0.1", host = null))
        assertEquals(false, allowed(local = "127.0.0.1", host = "[::1"))
    }

    @Test
    fun aLoopbackHostNameOnLoopbackPasses() {
        listOf("localhost:80", "0.0.0.0:80", "[::1]:80", "127.5.5.5:80", "[::]:80", "LOCALHOST", "[0:0:0:0:0:0:0:1]:80")
            .forEach { assertEquals(it, true, allowed(local = "127.0.0.1", host = it)) }
        // upstream's host_name stops at the first colon, so an unbracketed IPv6 has an empty name
        assertEquals(false, allowed(host = "::1"))
    }

    @Test
    fun anyHostPassesOnANonLoopbackAddress() {
        assertEquals(true, allowed(local = "192.168.1.5", host = "evil.example:80"))
        assertEquals(true, allowed(local = "192.168.1.5", host = null))
        assertEquals(true, allowed(local = "0.0.0.0", host = "evil.example"))
    }

    @Test
    fun theOriginMustBeTheHost() {
        assertEquals(true, allowed(host = "localhost:80", origin = "HTTP://LOCALHOST:80"))
        assertEquals(true, allowed(host = "localhost:80", origin = "http://localhost:80"))
        assertEquals(false, allowed(host = "localhost:80", origin = "null"))
        assertEquals(false, allowed(host = "localhost:80", origin = "localhost:80"))
        assertEquals(false, allowed(host = "localhost:80", origin = "http://localhost:81"))
        assertEquals(false, allowed(host = "localhost:80", origin = "http://evil.example"))
        // an empty Origin is no Origin
        assertEquals(true, allowed(host = "localhost:80", origin = ""))
    }

    // upstream's ascii_lower folds A-Z only: the Kelvin sign is not a K
    @Test
    fun caseIsFoldedInAsciiOnly() {
        assertEquals(false, allowed(local = "10.0.0.1", host = "k.example", origin = "http://K.example"))
        assertEquals(true, allowed(local = "10.0.0.1", host = "K.example", origin = "http://k.EXAMPLE"))
    }

    @Test
    fun fetchSiteDecidesARequestWithoutAnOrigin() {
        assertEquals(false, allowed(site = "same-site"))
        assertEquals(false, allowed(site = "cross-site"))
        assertEquals(true, allowed(site = "cross-site", mode = "navigate", frontend = true))
        assertEquals(false, allowed(site = "cross-site", mode = "navigate", frontend = false))
        assertEquals(false, allowed(site = "cross-site", mode = "navigate", method = "POST", frontend = true))
        assertEquals(false, allowed(site = "cross-site", mode = "no-cors", frontend = true))
        assertEquals(true, allowed(site = "none"))
        assertEquals(true, allowed(site = "same-origin"))
        assertEquals(true, allowed(site = null))
    }

    // the Origin is looked at first: a cross-site navigation that carries one is judged by it
    @Test
    fun anOriginIsJudgedBeforeFetchSite() {
        assertEquals(
            false,
            allowed(origin = "http://evil.example", site = "cross-site", mode = "navigate", frontend = true),
        )
    }

    @Test
    fun everyIpv6LoopbackFormIsLoopbackAndNoOtherAddressIs() {
        listOf("::1", "0:0:0:0:0:0:0:1", "0000:0000:0000:0000:0000:0000:0000:0001", "::1%lo0", "::ffff:127.0.0.1")
            .forEach { assertEquals(it, true, isLoopbackAddress(it)) }
        listOf("::", "::2", "fe80::1", "2001:db8::1", "::ffff:128.0.0.1", "::ffff:127.0.0.256", "not:an:address")
            .forEach { assertEquals(it, false, isLoopbackAddress(it)) }
    }

    @Test
    fun anIpv4OctetOver255IsNotLoopback() {
        assertEquals(true, isLoopbackAddress("127.255.255.255"))
        assertEquals(false, isLoopbackAddress("127.256.0.1"))
        assertEquals(false, isLoopbackAddress("127.0.256.1"))
        assertEquals(false, isLoopbackAddress("127.0.0.256"))
        assertEquals(false, isLoopbackAddress("127.0.0.99999999999"))
        assertEquals(false, isLoopbackAddress("128.0.0.1"))
        assertEquals(false, isLoopbackAddress("127.0.0"))
        assertEquals(false, isLoopbackAddress("127.0.0.1.5"))
        assertEquals(false, isLoopbackAddress("localhost"))
    }
}
