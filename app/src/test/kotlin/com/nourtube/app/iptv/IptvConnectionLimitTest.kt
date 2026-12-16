package com.nourtube.app.iptv

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The connection allowance the Xtream portal reports — the actual answer to "the app drops when
 * many people use it". A subscription is sold with a `max_connections` cap; past it the portal
 * refuses the next stream, which on a phone is indistinguishable from the app breaking.
 */
class IptvConnectionLimitTest {

    // Plain (escaped) strings rather than raw ones: the JSON here is dense with quotes, and a raw
    // string ending in one runs straight into the closing delimiter.
    private fun loginBody(extra: String) =
        "{\"user_info\":{\"username\":\"nv2egy\",\"auth\":1,\"status\":\"Active\"," +
            "\"exp_date\":\"1786000000\"$extra}}"

    @Test
    fun `parses the connection allowance the portal reports as strings`() {
        val info = parseXtreamAccountInfo(loginBody(",\"max_connections\":\"2\",\"active_cons\":\"1\""))
        assertEquals(2, info?.maxConnections)
        assertEquals(1, info?.activeConnections)
    }

    @Test
    fun `parses them as numbers too — portals are inconsistent about this`() {
        val info = parseXtreamAccountInfo(loginBody(",\"max_connections\":2,\"active_cons\":0"))
        assertEquals(2, info?.maxConnections)
        assertEquals(0, info?.activeConnections)
    }

    @Test
    fun `a portal that omits them still parses`() {
        val info = parseXtreamAccountInfo(loginBody(""))
        assertEquals("nv2egy", info?.username)
        assertNull(info?.maxConnections)
        assertNull(info?.activeConnections)
        assertFalse(info!!.isAtConnectionLimit)
    }

    @Test
    fun `at the limit is true only when every allowed connection is in use`() {
        assertTrue(IptvAccountInfo("u", null, maxConnections = 1, activeConnections = 1).isAtConnectionLimit)
        assertTrue(IptvAccountInfo("u", null, maxConnections = 2, activeConnections = 3).isAtConnectionLimit)
        assertFalse(IptvAccountInfo("u", null, maxConnections = 2, activeConnections = 1).isAtConnectionLimit)
    }

    @Test
    fun `unknown numbers never claim the limit is reached`() {
        assertFalse(IptvAccountInfo("u", null, maxConnections = null, activeConnections = 5).isAtConnectionLimit)
        assertFalse(IptvAccountInfo("u", null, maxConnections = 2, activeConnections = null).isAtConnectionLimit)
        // A portal reporting 0 allowed is reporting nonsense — don't turn that into a scary warning.
        assertFalse(IptvAccountInfo("u", null, maxConnections = 0, activeConnections = 0).isAtConnectionLimit)
    }
}
