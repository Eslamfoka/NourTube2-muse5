package com.nourtube.app.vpn

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Tests for the VPN Gate CSV parser that replaced the dead `site43.mobilejumps.org` endpoint.
 * The sample rows mirror the real catalog's shape (verified against a live fetch).
 */
class VpnGateCsvTest {

    /** A minimal but valid `.ovpn`, base64'd — what column 14 actually carries. */
    private fun ovpn(remote: String): String {
        val config = "client\ndev tun\nproto udp\nremote $remote 1194\n"
        return java.util.Base64.getEncoder().encodeToString(config.toByteArray())
    }

    private fun row(
        host: String,
        ping: String,
        speed: String,
        countryLong: String,
        countryShort: String,
        config: String,
    ) = listOf(
        host, "1.2.3.4", "100", ping, speed, countryLong, countryShort,
        "5", "1000", "10", "100", "2weeks", "operator", "message", config,
    ).joinToString(",")

    private fun catalog(vararg rows: String) = buildString {
        appendLine("*vpn_servers")
        appendLine("#HostName,IP,Score,Ping,Speed,CountryLong,CountryShort,NumVpnSessions,Uptime,TotalUsers,TotalTraffic,LogType,Operator,Message,OpenVPN_ConfigData_Base64")
        rows.forEach { appendLine(it) }
        appendLine("*")
    }

    @Test
    fun `parses the real catalog shape into countries`() {
        val csv = catalog(
            row("public-vpn-185", "20", "559407918", "Japan", "JP", ovpn("jp.example")),
            row("vpn900123", "35", "12000000", "Korea Republic of", "KR", ovpn("kr.example")),
        )
        val result = parseVpnGateCsv(csv)
        assertEquals(2, result.size)
        assertEquals(listOf("Japan", "Korea Republic of"), result.map { it.country })
        assertTrue(result[0].servers[0].ovpnConfig.contains("remote jp.example 1194"))
    }

    @Test
    fun `the marker and header lines are not treated as servers`() {
        assertTrue(parseVpnGateCsv("*vpn_servers\n#HostName,IP\n*").isEmpty())
        assertTrue(parseVpnGateCsv("").isEmpty())
    }

    @Test
    fun `server labels carry the numbers you would pick a server on`() {
        val csv = catalog(row("public-vpn-185", "20", "559407918", "Japan", "JP", ovpn("jp.example")))
        val name = parseVpnGateCsv(csv)[0].servers[0].serverName
        assertTrue("expected the host in '$name'", name.contains("public-vpn-185"))
        assertTrue("expected a speed in '$name'", name.contains("Mbps"))
        assertTrue("expected a ping in '$name'", name.contains("20ms"))
    }

    @Test
    fun `a row whose config is not valid base64 is dropped, not crashed on`() {
        val csv = catalog(row("bad", "10", "1000000", "Nowhere", "XX", "!!!not base64!!!"))
        assertTrue(parseVpnGateCsv(csv).isEmpty())
    }

    @Test
    fun `a config with no remote line is dropped — it could never connect`() {
        val useless = java.util.Base64.getEncoder().encodeToString("client\ndev tun\n".toByteArray())
        val csv = catalog(row("empty", "10", "1000000", "Nowhere", "XX", useless))
        assertTrue(parseVpnGateCsv(csv).isEmpty())
    }

    @Test
    fun `short rows are skipped rather than throwing`() {
        val csv = "*vpn_servers\nhost,1.2.3.4,100\n*"
        assertTrue(parseVpnGateCsv(csv).isEmpty())
    }

    @Test
    fun `servers within a country are ordered fastest first and capped`() {
        val rows = (1..12).map {
            row("host$it", "10", "${it * 1_000_000}", "Japan", "JP", ovpn("jp$it.example"))
        }.toTypedArray()
        val servers = parseVpnGateCsv(catalog(*rows))[0].servers
        assertEquals(8, servers.size)
        assertTrue("fastest should be first", servers[0].serverName.contains("host12"))
    }

    @Test
    fun `country codes become flag emoji`() {
        assertEquals("🇯🇵", flagEmojiFor("JP"))
        assertEquals("🇪🇬", flagEmojiFor("eg"))
        assertEquals("", flagEmojiFor("XYZ"))
        assertEquals("", flagEmojiFor(""))
    }

    // ---- 0.20.6: the bundled OpenVPN binary is a 2.5_master snapshot that rejects `data-ciphers` ----

    @Test
    fun `data-ciphers is stripped — the bundled binary treats it as a fatal error`() {
        val config = """
            client
            dev tun
            cipher AES-128-CBC
            data-ciphers AES-128-CBC
            auth SHA1
        """.trimIndent()
        val out = sanitizeOvpnConfig(config)
        assertTrue("data-ciphers should be gone: $out", !out.lineSequence().any { it.trim().startsWith("data-ciphers") })
        // The redundant line is all that goes — `cipher` still specifies the same algorithm.
        assertTrue(out.contains("cipher AES-128-CBC"))
        assertTrue(out.contains("auth SHA1"))
        assertTrue(out.contains("client"))
    }

    @Test
    fun `data-ciphers-fallback goes too`() {
        val out = sanitizeOvpnConfig("client\ndata-ciphers-fallback AES-128-CBC\nauth SHA1")
        assertTrue(out, !out.contains("data-ciphers-fallback"))
        assertTrue(out, out.contains("auth SHA1"))
    }

    @Test
    fun `inline certificate blocks are never inspected`() {
        // Base64 is opaque data, not directives. A line inside a block that happened to begin with a
        // matched word must survive, or the certificate would be silently corrupted.
        val config = "client\n<ca>\ndata-ciphers-looking-base64\nMIIFazCCA1Og\n</ca>\ndata-ciphers AES-128-CBC\nauth SHA1"
        val out = sanitizeOvpnConfig(config)
        assertTrue("cert body must survive: $out", out.contains("data-ciphers-looking-base64"))
        assertTrue("cert body must survive: $out", out.contains("MIIFazCCA1Og"))
        assertTrue("directive must go: $out", !out.contains("data-ciphers AES-128-CBC"))
    }

    @Test
    fun `a config with nothing to strip comes back unchanged`() {
        val config = "client\ndev tun\nremote a.example 1194\ncipher AES-128-CBC"
        assertEquals(config, sanitizeOvpnConfig(config))
    }

    @Test
    fun `matching is case-insensitive and tolerates indentation`() {
        val out = sanitizeOvpnConfig("client\n   DATA-CIPHERS AES-128-CBC\nauth SHA1")
        assertTrue(out, !out.lowercase().contains("data-ciphers"))
    }

    @Test
    fun `every server in a parsed catalog yields a config the binary can parse`() {
        val csv = catalog(row("h", "10", "1000000", "Japan", "JP", ovpn("jp.example")))
        val cfg = sanitizeOvpnConfig(parseVpnGateCsv(csv)[0].servers[0].ovpnConfig)
        assertTrue(cfg.contains("remote jp.example 1194"))
        assertTrue(!cfg.contains("data-ciphers"))
    }
}
