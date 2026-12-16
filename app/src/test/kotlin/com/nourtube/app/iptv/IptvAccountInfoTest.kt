package com.nourtube.app.iptv

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class IptvAccountInfoTest {

    @Test
    fun `parses username and exp_date from login body`() {
        val json = """{"user_info":{"username":"ui1535300","auth":1,"status":"Active","exp_date":"1786579200"}}"""
        val info = parseXtreamAccountInfo(json)
        assertEquals("ui1535300", info?.username)
        assertEquals(1786579200L, info?.expDateUnixSeconds)
    }

    @Test
    fun `null exp_date is tolerated`() {
        assertEquals(
            IptvAccountInfo("u", null),
            parseXtreamAccountInfo("""{"user_info":{"username":"u","auth":1,"exp_date":null}}"""),
        )
    }

    @Test
    fun `missing user_info or garbage input parses to null`() {
        assertNull(parseXtreamAccountInfo("""{"server_info":{}}"""))
        assertNull(parseXtreamAccountInfo("not json"))
        assertNull(parseXtreamAccountInfo(""))
    }

    @Test
    fun `formats expiration date or NA`() {
        assertEquals("N/A", formatExpirationDate(null))
        // 2026-08-13 UTC; assert only the year so the test is timezone-proof.
        assertTrue(formatExpirationDate(1786579200L).contains("2026"))
    }
}
