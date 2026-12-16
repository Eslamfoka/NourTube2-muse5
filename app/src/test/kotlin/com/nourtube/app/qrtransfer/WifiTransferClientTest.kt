package com.nourtube.app.qrtransfer

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * [WifiTransferClient.isTransferUrl] is a **security boundary**, not a convenience check.
 *
 * The receiving screen points a camera at the world and will decode any QR in front of it — a
 * poster, a payment code, a sticker someone put on a wall. If a scanned URL were followed blindly,
 * this screen would become a way to make the app fetch whatever an attacker can get in front of the
 * lens. So the shape is pinned exactly: plain http, a literal IPv4 on the local network, a port, and
 * a 32-hex-character single-use token.
 */
class WifiTransferClientTest {

    @Test
    fun `accepts a URL of exactly the shape the sender produces`() {
        val token = "a".repeat(32)
        assertTrue(WifiTransferClient.isTransferUrl("http://192.168.1.42:41234/$token"))
        assertTrue(WifiTransferClient.isTransferUrl("http://10.0.0.5:8080/${"0123456789abcdef".repeat(2)}"))
    }

    @Test
    fun `tolerates surrounding whitespace from a scan`() {
        assertTrue(WifiTransferClient.isTransferUrl("  http://192.168.1.42:41234/${"b".repeat(32)}\n"))
    }

    @Test
    fun `rejects a hostname, which is how an attacker would point it off-network`() {
        assertFalse(WifiTransferClient.isTransferUrl("http://evil.example.com:8080/${"a".repeat(32)}"))
    }

    @Test
    fun `rejects https and other schemes, and anything with a path beyond the token`() {
        val token = "a".repeat(32)
        assertFalse(WifiTransferClient.isTransferUrl("https://192.168.1.42:41234/$token"))
        assertFalse(WifiTransferClient.isTransferUrl("file:///etc/passwd"))
        assertFalse(WifiTransferClient.isTransferUrl("http://192.168.1.42:41234/$token/../secret"))
        assertFalse(WifiTransferClient.isTransferUrl("http://192.168.1.42:41234/$token?x=1"))
    }

    @Test
    fun `rejects a token of the wrong length or alphabet`() {
        assertFalse(WifiTransferClient.isTransferUrl("http://192.168.1.42:41234/${"a".repeat(31)}"))
        assertFalse(WifiTransferClient.isTransferUrl("http://192.168.1.42:41234/${"a".repeat(33)}"))
        assertFalse(WifiTransferClient.isTransferUrl("http://192.168.1.42:41234/${"Z".repeat(32)}"))
    }

    @Test
    fun `rejects a missing port and a missing token`() {
        assertFalse(WifiTransferClient.isTransferUrl("http://192.168.1.42/${"a".repeat(32)}"))
        assertFalse(WifiTransferClient.isTransferUrl("http://192.168.1.42:41234/"))
    }

    @Test
    fun `rejects ordinary QR content a camera will genuinely encounter`() {
        assertFalse(WifiTransferClient.isTransferUrl("https://youtube.com/watch?v=abc"))
        assertFalse(WifiTransferClient.isTransferUrl("WIFI:S:MyNetwork;T:WPA;P:hunter2;;"))
        assertFalse(WifiTransferClient.isTransferUrl("tel:+201234567890"))
        assertFalse(WifiTransferClient.isTransferUrl(""))
    }
}
