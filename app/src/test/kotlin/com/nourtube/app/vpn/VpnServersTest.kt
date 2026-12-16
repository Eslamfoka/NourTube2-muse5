package com.nourtube.app.vpn

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class VpnServersTest {

    @Test
    fun `parses countries and servers from the documented shape`() {
        val json = """
            {"servers":[
              {"country":"Egypt","flag":"eg.png","config_list":[
                 {"server_name":"Cairo-1","ovpn_config":"client\nremote a 1194","type":"free"},
                 {"server_name":"Cairo-2","ovpn_config":"client\nremote b 1194","type":"premium"}]},
              {"country":"USA","flag":"us.png","config_list":[
                 {"server_name":"New York","ovpn_config":"client\nremote c 1194","type":"free"}]}
            ]}
        """.trimIndent()
        val result = parseVpnServers(json)
        assertEquals(2, result.size)
        assertEquals("Egypt", result[0].country)
        assertEquals("eg.png", result[0].flag)
        assertEquals(2, result[0].servers.size)
        assertFalse(result[0].servers[0].isPremium)
        assertTrue(result[0].servers[1].isPremium)
        assertEquals("New York", result[1].servers[0].serverName)
    }

    @Test
    fun `accepts a bare top-level array too`() {
        val json = """[{"country":"X","flag":"","config_list":[{"server_name":"S","ovpn_config":"client","type":"free"}]}]"""
        val result = parseVpnServers(json)
        assertEquals(1, result.size)
        assertEquals("X", result[0].country)
    }

    @Test
    fun `drops servers with a blank ovpn config, and countries left with none`() {
        val json = """{"servers":[{"country":"X","flag":"","config_list":[{"server_name":"S","ovpn_config":"","type":"free"}]}]}"""
        assertTrue(parseVpnServers(json).isEmpty())
    }

    @Test
    fun `returns empty on malformed or empty json`() {
        assertTrue(parseVpnServers("not json at all").isEmpty())
        assertTrue(parseVpnServers("").isEmpty())
        assertTrue(parseVpnServers("{}").isEmpty())
    }

    @Test
    fun `defaults missing names, country, and type`() {
        val json = """{"servers":[{"config_list":[{"ovpn_config":"client\nremote x"}]}]}"""
        val result = parseVpnServers(json)
        assertEquals(1, result.size)
        assertEquals("Unknown", result[0].country)
        assertEquals("Server", result[0].servers[0].serverName)
        assertEquals("free", result[0].servers[0].type)
    }
}
